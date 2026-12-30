package app.moneta.sync.client

import app.moneta.server.ServerConfig
import app.moneta.server.ServerDeps
import app.moneta.server.auth.TokenGenerator
import app.moneta.server.db.Db
import app.moneta.server.db.query
import app.moneta.server.module
import app.moneta.server.rates.RatesJob
import app.moneta.server.rates.RatesRepository
import app.moneta.server.rates.RatesSources
import app.moneta.sync.client.web.BrowserTabs
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Clock
import kotlin.time.Duration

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

/** A browser with one page open. */
internal object OnlyTab : BrowserTabs {
    override val changes: StateFlow<Int> = MutableStateFlow(0)
    override fun announce() = Unit
    override suspend fun unsentElsewhere(): Long = 0
}
