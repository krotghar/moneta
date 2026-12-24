package app.moneta.server.connector

import app.cash.sqldelight.db.SqlDriver
import app.moneta.connector.ConnectorPrincipal
import app.moneta.connector.ConnectorTokenVerifier
import app.moneta.core.database.DesktopDatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.AppCalendar
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.repository.AccountRepository
import app.moneta.server.ServerConfig
import app.moneta.server.ServerDeps
import app.moneta.server.TestDatabase
import app.moneta.server.TestFiles
import app.moneta.server.db.Db
import app.moneta.server.joinFamily
import app.moneta.server.module
import app.moneta.sync.client.InMemorySyncTokenStore
import app.moneta.sync.client.api.KtorSyncApi
import app.moneta.sync.client.api.syncHttpClient
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.SyncJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.sse.SSE
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.todayIn
import org.koin.core.Koin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Clock

/** Вход коннектора для тестов: токены выдаются прямо в тесте, отзыв не проверяется (его проверяет бэкенд). */
class TestVerifier : ConnectorTokenVerifier {
    private val tokens = ConcurrentHashMap<String, ConnectorPrincipal>()
    override val resourceMetadataUrl = "https://moneta.example.com/.well-known/oauth-protected-resource"

    fun issue(principal: ConnectorPrincipal): String = UUID.randomUUID().toString().also { tokens[it] = principal }

    override suspend fun verify(accessToken: String): ConnectorPrincipal? = tokens[accessToken]
}

/** Сервер на настоящем порту с embedded Postgres. */
class ConnectorServer(
    connectorUrl: String = "http://127.0.0.1:8080/mcp",
    verifier: TestVerifier? = TestVerifier(),
) : AutoCloseable {
    val secret: String = UUID.randomUUID().toString()
    val db = Db(TestDatabase.create())
    val verifier: TestVerifier? = verifier
    private val server: EmbeddedServer<*, *> = run {
        val config = ServerConfig(
            dbUrl = "unused", dbUser = "unused", dbPassword = "unused", bootstrapSecret = secret, ratesEnabled = false,
            authRateLimitPerMinute = 1_000, reportFilesDir = TestFiles.newDir().toString(), connectorUrl = connectorUrl,
        )
        val deps = ServerDeps(db, Clock.System, config, connectorVerifier = verifier)
        embeddedServer(Netty, port = 0, host = "127.0.0.1") { module(deps) }.start(wait = false)
    }
    val url: String = "http://127.0.0.1:" + runBlocking { server.engine.resolvedConnectors().first().port }
    val mcpUrl: String = "$url/mcp"
    val http = HttpClient(CIO) {
        install(SSE)
        // Помощники из TestSupport зовут пути без адреса.
        defaultRequest { url(this@ConnectorServer.url) }
        install(ContentNegotiation) { json(SyncJson) }
    }

    /** Подключение коннектора: новое устройство нового участника семьи телефона [phone]. */
    suspend fun connect(phone: Phone): Pair<SessionResponse, String> {
        val session = http.joinFamily(phone.engine.createInvite().code)
        val principal = ConnectorPrincipal(
            UUID.fromString(session.familyId), UUID.fromString(session.memberId), UUID.fromString(session.deviceId),
        )
        return session to verifier!!.issue(principal)
    }

    override fun close() {
        http.close()
        server.stop(100, 1_000)
    }
}

/** Куда синкается телефон. */
class ConnectorPhoneTarget(val url: String, val secret: String)

/** Телефон: своя база, репозитории и настоящий синк по HTTP. */
class Phone(private val server: ConnectorPhoneTarget) : AutoCloseable {
    constructor(server: ConnectorServer) : this(ConnectorPhoneTarget(server.url, server.secret))

    private val dir: File = TestFiles.newDir().toFile()
    private val graph = koinApplication {
        modules(databaseModule(DesktopDatabasePlatform(File(dir, "moneta.db"))), module { single<Clock> { Clock.System } })
    }
    val koin: Koin get() = graph.koin
    private val client = syncHttpClient()
    val tokens = InMemorySyncTokenStore()
    val database: MonetaDatabase = koin.get()
    val engine = SyncEngine(database, koin.get<SqlDriver>(), KtorSyncApi(client), tokens, Clock.System, Dispatchers.IO)

    inline fun <reified T : Any> get(): T = koin.get()

    val today: LocalDate get() = Clock.System.todayIn(AppCalendar.timeZone)

    suspend fun createFamily(name: String = "Family") = engine.createFamily(server.url, server.secret, name, "Owner", "Phone")

    suspend fun sync() = check(engine.syncOnce().ok) { "Phone sync failed: ${engine.status.value}" }

    suspend fun account(
        name: String,
        startBalanceMinor: Long,
        currency: String = "AMD",
        archived: Boolean = false,
    ) = get<AccountRepository>().create(
        AccountInput(
            name, AccountType.CARD, CurrencyCode(currency), inBudget = true, archived = archived, startBalanceMinor,
            LocalDate(2024, 1, 1), loanTerms = null,
        ),
    )

    /** Имя счёта → остаток на сегодня, как их считает приложение. */
    suspend fun balances(): Map<String, String> {
        val accounts = get<AccountRepository>()
        val balances = accounts.observeBalances(today).first().associate { it.accountId to it.balance }
        return accounts.observeAccounts().first().associate { account ->
            val balance = balances[account.id] ?: Money.zero(account.currency)
            account.name to "${balance.toDecimalString()} ${balance.currency.value}"
        }
    }

    override fun close() {
        client.close()
        graph.close()
        dir.deleteRecursively()
    }
}
