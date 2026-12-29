package app.moneta.sync.client

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.database.DesktopDatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.common.UpdateGate
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.server.ServerConfig
import app.moneta.server.ServerDeps
import app.moneta.server.auth.TokenGenerator
import app.moneta.server.db.Db
import app.moneta.server.db.query
import app.moneta.server.module
import app.moneta.server.rates.RatesJob
import app.moneta.server.rates.RatesRepository
import app.moneta.server.rates.RatesSources
import app.moneta.sync.client.api.KtorSyncApi
import app.moneta.sync.client.api.syncHttpClient
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.client.web.BrowserTabs
import io.ktor.client.plugins.cookies.CookiesStorage
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.koin.core.Koin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

/** One embedded Postgres per JVM; every [TestServer] gets its own database and a real Netty port. */
private object Postgres {
    val instance: EmbeddedPostgres by lazy { EmbeddedPostgres.builder().start() }
    private val counter = AtomicInteger()

    fun newDatabase(): javax.sql.DataSource {
        val name = "client_${counter.incrementAndGet()}"
        instance.postgresDatabase.connection.use { it.createStatement().execute("create database $name") }
        return instance.getDatabase("postgres", name).also(Db::migrate)
    }
}

class TestServer(connectorUrl: String = "", clock: Clock = Clock.System) : AutoCloseable {
    val secret: String = UUID.randomUUID().toString()
    private val deps = ServerDeps(
        Db(Postgres.newDatabase()),
        clock,
        ServerConfig(dbUrl = "unused", dbUser = "unused", dbPassword = "unused", bootstrapSecret = secret, ratesEnabled = false, authRateLimitPerMinute = 1_000, connectorUrl = connectorUrl),
        null,
        TokenGenerator(),
    )
    private val server: EmbeddedServer<*, *> = embeddedServer(Netty, port = 0, host = "127.0.0.1") { module(deps) }.start(wait = false)
    val url: String = "http://127.0.0.1:" + runBlocking { server.engine.resolvedConnectors().first().port }

    /** One run of the server's own rates job, which the running server repeats every few hours. */
    suspend fun refreshRates(sources: RatesSources) = ratesJob(sources).cycle()

    /** The same run without the history load: the server as it was before it. */
    suspend fun refreshDailyRates(sources: RatesSources) = ratesJob(sources).refresh()

    fun recordCount(type: String): Long = deps.db.tx { c ->
        c.query("select count(*) from sync_record where entity_type = ?", type) { it.getLong(1) }.single()
    }

    private fun ratesJob(sources: RatesSources) =
        RatesJob(sources, RatesRepository(deps.db), deps.db, deps.clock, historyPause = Duration.ZERO)

    override fun close() = server.stop(100, 1_000)
}

/** A settable clock shared by the repositories and the sync engine of one client. */
class MutableClock(var millis: Long) : Clock {
    override fun now(): Instant = Instant.fromEpochMilliseconds(millis)
}

/** One device: its own database file, repositories, token store and engine. */
class TestClient(
    val name: String,
    startMillis: Long,
    vacuumMinFreeBytes: Long = SyncEngine.DEFAULT_VACUUM_MIN_FREE_BYTES,
    updateGate: UpdateGate = UpdateGate.None,
    val tokens: SyncTokenStore = InMemorySyncTokenStore(),
    lock: Mutex = SyncEngine.processLock,
    /** The cookies of the browser this client is a tab of. */
    cookies: CookiesStorage? = null,
    wrapApi: (SyncApi) -> SyncApi = { it },
) : AutoCloseable {
    private val dir: File = Files.createTempDirectory("moneta-sync-$name").toFile()
    val clock = MutableClock(startMillis)
    val koin: Koin = koinApplication {
        modules(databaseModule(DesktopDatabasePlatform(File(dir, "moneta.db"))), module { single<Clock> { clock } })
    }.koin
    private val http = syncHttpClient().let { http ->
        if (cookies == null) http else http.config { install(HttpCookies) { storage = cookies } }
    }
    val database: MonetaDatabase = koin.get()
    val accounts: AccountRepository = koin.get()
    val categories: CategoryRepository = koin.get()
    val payees: PayeeRepository = koin.get()
    val tags: TagRepository = koin.get()
    val operations: OperationRepository = koin.get()
    val api: SyncApi = wrapApi(KtorSyncApi(http))
    val engine = SyncEngine(database, koin.get<SqlDriver>(), api, tokens, clock, Dispatchers.IO, vacuumMinFreeBytes = vacuumMinFreeBytes, updateGate = updateGate, lock = lock)

    inline fun <reified T : Any> get(): T = koin.get()

    fun advance(minutes: Int) {
        clock.millis += minutes * 60_000L
    }

    override fun close() {
        http.close()
        koin.close()
        dir.deleteRecursively()
    }
}

internal fun TestClient.syncedState(): List<app.moneta.sync.client.codec.LocalRecord> =
    database.transactionWithResult {
        app.moneta.sync.client.codec.Codecs.all.flatMap { it.readAll(database.syncQueries) }.sortedBy { "${it.type}|${it.id}" }
    }

/** A browser with one page open. */
internal object OnlyTab : BrowserTabs {
    override val changes: StateFlow<Int> = MutableStateFlow(0)
    override fun announce() = Unit
    override suspend fun unsentElsewhere(): Long = 0
}
