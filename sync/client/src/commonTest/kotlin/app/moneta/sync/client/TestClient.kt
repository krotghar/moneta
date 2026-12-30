package app.moneta.sync.client

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.common.UpdateGate
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.sync.client.api.KtorSyncApi
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.api.syncHttpClient
import app.moneta.sync.client.engine.SyncEngine
import io.ktor.client.plugins.cookies.CookiesStorage
import io.ktor.client.plugins.cookies.HttpCookies
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.koin.core.Koin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** A database file of one device in a new temporary directory. */
expect class TestDatabaseFiles(name: String) {
    val platform: DatabasePlatform
    fun delete()
}

/** A setting of the run, absent on most of them: `-P<name>=…`. */
expect fun testSetting(name: String): String?

/** For the tests that wait for the database with a time limit: `runTest` alone skips the waiting. */
internal fun runInRealTime(block: suspend CoroutineScope.() -> Unit) = runTest(timeout = 2.minutes) { withContext(Dispatchers.Default, block) }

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
    private val files = TestDatabaseFiles(name)
    val clock = MutableClock(startMillis)
    val koin: Koin = koinApplication {
        modules(databaseModule(files.platform), module { single<Clock> { clock } })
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
    val engine = SyncEngine(database, koin.get<SqlDriver>(), api, tokens, clock, files.platform.dispatcher, vacuumMinFreeBytes = vacuumMinFreeBytes, updateGate = updateGate, lock = lock)

    inline fun <reified T : Any> get(): T = koin.get()

    fun advance(minutes: Int) {
        clock.millis += minutes * 60_000L
    }

    override fun close() {
        http.close()
        koin.close()
        files.delete()
    }
}

internal fun TestClient.syncedState(): List<app.moneta.sync.client.codec.LocalRecord> =
    database.transactionWithResult {
        app.moneta.sync.client.codec.Codecs.all.flatMap { it.readAll(database.syncQueries) }.sortedBy { "${it.type}|${it.id}" }
    }
