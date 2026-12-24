package app.moneta.server.connector

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.connector.ConnectorBackend
import app.moneta.connector.ConnectorPrincipal
import app.moneta.connector.connector
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.rates.ServerRatesWriter
import app.moneta.core.rates.di.newRatesModule
import app.moneta.server.ServerConfig
import app.moneta.server.ServerDeps
import app.moneta.server.TestDatabase
import app.moneta.server.TestFiles
import app.moneta.server.db.Db
import app.moneta.server.db.update
import app.moneta.server.joinFamily
import app.moneta.server.module
import app.moneta.server.rates.RatesRepository
import app.moneta.server.sync.SyncService
import app.moneta.sync.client.InMemorySyncTokenStore
import app.moneta.sync.client.ServerRatesAdapter
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.SyncJson
import app.moneta.sync.protocol.merge.SyncRecord
import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.modelcontextprotocol.kotlin.sdk.client.mcpStreamableHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.slf4j.LoggerFactory
import java.lang.reflect.Proxy
import java.util.Properties
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.test.Test
import kotlin.time.Clock
import kotlin.time.TimeSource

private const val ACCOUNTS = 10
private const val CATEGORIES = 60
private const val PAYEES = 300
private const val MONTHS = 36
private const val COLD_STARTS = 4
private const val WARM_REPEATS = 5

private val CURRENCIES = (
    "USD EUR RUB GEL GBP CHF CNY JPY AED TRY KZT UAH BYN PLN CZK SEK NOK DKK HUF RON BGN RSD INR THB VND IDR MYR SGD HKD KRW " +
        "CAD AUD NZD BRL ARS MXN ZAR EGP ILS SAR QAR KGS UZS TJS MDL"
    ).split(" ")

/** Обращения к бэкенду с отметками времени: из них складывается разбивка холодного старта. */
private class TimingBackend(private val inner: ConnectorBackend) : ConnectorBackend {
    class Call(val kind: String, val startNanos: Long, val endNanos: Long)

    val calls = CopyOnWriteArrayList<Call>()

    private suspend fun <T> timed(kind: String, block: suspend () -> T): T {
        val start = System.nanoTime()
        return block().also { calls += Call(kind, start, System.nanoTime()) }
    }

    override suspend fun pull(principal: ConnectorPrincipal, after: Long, limit: Int) = timed("pull") { inner.pull(principal, after, limit) }

    override suspend fun push(principal: ConnectorPrincipal, records: List<SyncRecord>) = timed("push") { inner.push(principal, records) }

    override suspend fun rates(principal: ConnectorPrincipal, after: Long, limit: Int) =
        timed("rates") { inner.rates(principal, after, limit) }

    override suspend fun family(principal: ConnectorPrincipal) = timed("family") { inner.family(principal) }
}

/** Сервер с коннектором, бэкенд которого хронометрируется. */
private class BenchmarkServer(val db: Db, secret: String) : AutoCloseable {
    val verifier = TestVerifier()
    val real: ConnectorBackend = ServerConnectorBackend(db, SyncService(db, Clock.System), RatesRepository(db))
    val backend = TimingBackend(real)
    private val server = embeddedServer(Netty, port = 0, host = "127.0.0.1") {
        val config = ServerConfig(
            dbUrl = "unused", dbUser = "unused", dbPassword = "unused", bootstrapSecret = secret, ratesEnabled = false,
            authRateLimitPerMinute = 1_000, reportFilesDir = TestFiles.newDir().toString(),
        )
        module(ServerDeps(db, Clock.System, config))
        connector("http://127.0.0.1:8080/mcp", verifier, backend, Clock.System)
    }.start(wait = false)
    val url = "http://127.0.0.1:" + runBlocking { server.engine.resolvedConnectors().first().port }
    val http = HttpClient(CIO) {
        // Умолчание 15 с меньше холодного старта с длинной историей курсов.
        engine { requestTimeout = 120_000 }
        install(SSE)
        install(ContentNegotiation) { json(SyncJson) }
        defaultRequest { url(this@BenchmarkServer.url) }
    }

    override fun close() {
        http.close()
        server.stop(100, 1_000)
    }
}

/**
 * Замер реплики на синтетике за три года. Гоняется отдельно: `./gradlew :server:connectorBenchmark` (кучу, один
 * процессор и SerialGC задаёт задача). Postgres — отдельный процесс и под ограничения не попадает.
 */
class ReplicaBenchmark {
    private val started = TimeSource.Monotonic.markNow()

    private class Family(val label: String, val sessions: List<SessionResponse>)

    @Test
    fun measure() = runBlocking {
        (LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger).level = Level.ERROR
        val db = Db(TestDatabase.create())
        val secret = UUID.randomUUID().toString()
        val families = BenchmarkServer(db, secret).use { server ->
            listOf(8_000, 25_000).map { size -> createFamily(server, secret, size) }
        }
        report("Данные созданы за ${started.elapsedNow().inWholeSeconds} с")

        addRates(db, days = 30)
        report("Курсы: ${CURRENCIES.size} валют за 30 дней")
        families.forEach { measure(db, secret, it, COLD_STARTS) }
        addRates(db, days = 365)
        report("Курсы: ${CURRENCIES.size} валют за 365 дней")
        // Длинная история курсов делает холодный старт долгим, а на память почти не влияет: одного старта достаточно.
        families.forEach { measure(db, secret, it, coldStarts = 1) }
        report("Всего ${started.elapsedNow().inWholeSeconds} с")
    }

    private fun report(line: String) = println("[benchmark] $line")

    /** Семья примерно из [size] записей: телефон заполняет свою базу и заводит семью. */
    private suspend fun createFamily(server: BenchmarkServer, secret: String, size: Int): Family {
        val random = Random(size)
        Phone(ConnectorPhoneTarget(server.url, secret)).use { phone ->
            val accounts = List(ACCOUNTS) { phone.account("Счёт $it", 10_000_000, listOf("AMD", "AMD", "USD", "EUR")[it % 4]) }
            val categories = phone.get<CategoryRepository>().let { repository ->
                List(CATEGORIES) {
                    repository.create(CategoryInput(null, "Категория $it", CategoryKind.EXPENSE, archived = false, color = null, icon = null))
                }
            }
            val payees = phone.get<PayeeRepository>().let { repository -> List(PAYEES) { repository.create("Получатель $it") } }
            val operations = size - ACCOUNTS - CATEGORIES - PAYEES
            val items = List(operations) { index ->
                // Месяцы заполнены неравномерно: каждый третий вдвое плотнее.
                val month = (index * MONTHS / operations).let { if (random.nextInt(4) == 0) it - it % 3 else it }
                val date = phone.today.minus(DatePeriod(months = month, days = random.nextInt(28)))
                val details = OperationDetails.Expense(
                    accounts[random.nextInt(accounts.size)], random.nextLong(100, 100_000),
                    categories[random.nextInt(categories.size)], payees[random.nextInt(payees.size)],
                )
                NewOperation(OperationInput(date, details, "Комментарий $index", emptySet()), null, null, null)
            }
            phone.get<OperationRepository>().createAll(items)
            phone.createFamily()
            val sessions = List(COLD_STARTS + 1) { server.http.joinFamily(phone.engine.createInvite().code) }
            report("Семья ~$size записей: $operations операций")
            return Family("~$size записей", sessions)
        }
    }

    private fun addRates(db: Db, days: Int) = db.tx { c ->
        c.update(
            """insert into official_rate (date, currency, rate, source, fetched_at, revision)
               select d::date, currency, 3875000000000, 'CBA', now(), nextval('rates_revision_seq')
               from generate_series(current_date - (? - 1), current_date, interval '1 day') d, unnest(?) currency
               on conflict (date, currency) do nothing""",
            days, c.createArrayOf("text", CURRENCIES.toTypedArray()),
        )
    }

    private suspend fun measure(db: Db, secret: String, family: Family, coldStarts: Int) {
        BenchmarkServer(db, secret).use { server ->
            report("— ${family.label}")
            memory(0)
            val cold = mutableListOf<List<Long>>()
            // Последняя сессия — для реплики, на которой меряется запись.
            val sessions = family.sessions.take(coldStarts)
            sessions.forEachIndexed { index, session ->
                val token = server.verifier.issue(principal(session))
                val client = server.http.mcpStreamableHttp("${server.url}/mcp") { header(HttpHeaders.Authorization, "Bearer $token") }
                server.backend.calls.clear()
                val start = System.nanoTime()
                check(client.callTool("list_accounts", emptyMap()).isError != true)
                val end = System.nanoTime()
                cold += breakdown(server.backend.calls, start, end)
                if (index == sessions.lastIndex) {
                    val warm = List(WARM_REPEATS) {
                        val mark = TimeSource.Monotonic.markNow()
                        check(client.callTool("list_accounts", emptyMap()).isError != true)
                        mark.elapsedNow().inWholeMilliseconds
                    }
                    report("тёплый list_accounts, медиана: ${median(warm)} мс")
                }
                client.close()
                if (index + 1 in listOf(1, 2, 4)) memory(index + 1)
            }
            report("холодный старт, первый для семьи: ${describe(cold.first())}")
            val rest = cold.drop(1)
            if (rest.isNotEmpty()) {
                val medians = List(rest.first().size) { part -> median(rest.map { it[part] }) }
                report("холодный старт, медиана следующих ${rest.size}: ${describe(medians)}")
            }
            write(server, family.sessions.last())
        }
    }

    private fun principal(session: SessionResponse) = ConnectorPrincipal(
        UUID.fromString(session.familyId), UUID.fromString(session.memberId), UUID.fromString(session.deviceId),
    )

    /** Всего, создание базы, pull, применение, курсы вместе с расчётом ответа — в миллисекундах. */
    private fun breakdown(calls: List<TimingBackend.Call>, start: Long, end: Long): List<Long> {
        val firstPull = calls.first { it.kind == "pull" }.startNanos
        val firstRates = calls.first { it.kind == "rates" }.startNanos
        val pull = calls.filter { it.kind == "pull" }.sumOf { it.endNanos - it.startNanos }
        return listOf(end - start, firstPull - start, pull, firstRates - firstPull - pull, end - firstRates).map { it / 1_000_000 }
    }

    private fun describe(parts: List<Long>) =
        "${parts[0]} мс (база ${parts[1]}, pull ${parts[2]}, применение ${parts[3]}, курсы и ответ ${parts[4]})"

    private fun median(values: List<Long>): Long = values.sorted()[values.size / 2]

    private fun memory(replicas: Int) {
        repeat(3) { System.gc() }
        val runtime = Runtime.getRuntime()
        val heap = (runtime.totalMemory() - runtime.freeMemory()) / 1_048_576
        val process = ProcessBuilder("ps", "-o", "rss=", "-p", ProcessHandle.current().pid().toString()).start()
        val rss = process.inputStream.bufferedReader().readText().trim().toLong() / 1024
        report("реплик $replicas: куча $heap МБ, RSS $rss МБ")
    }

    /**
     * Изменяющих инструментов пока нет, поэтому тёплая запись меряется теми же шагами на такой же реплике из открытого
     * API: обновление, локальная операция, отправка. Заодно — размер базы реплики.
     */
    private suspend fun write(server: BenchmarkServer, session: SessionResponse) {
        val principal = principal(session)
        val platform = object : DatabasePlatform {
            override val dispatcher = Dispatchers.IO.limitedParallelism(1)
            override fun createDriver(): SqlDriver =
                JdbcSqliteDriver("jdbc:sqlite::memory:", Properties().apply { put("foreign_keys", "true") }, MonetaDatabase.Schema)
        }
        val graph = koinApplication {
            modules(databaseModule(platform), newRatesModule(), module { single<Clock> { Clock.System } })
        }
        try {
            val driver = graph.koin.get<SqlDriver>()
            val engine = SyncEngine(
                graph.koin.get(), driver, inProcess(server.real, principal), InMemorySyncTokenStore(), Clock.System,
                platform.dispatcher, vacuumMinFreeBytes = Long.MAX_VALUE,
            )
            check(engine.signIn("in-process", session).ok)
            check(ServerRatesAdapter(engine, graph.koin.get<ServerRatesWriter>()).pull())
            engine.capture()
            val operations = graph.koin.get<OperationRepository>()
            val accountId = graph.koin.get<AccountRepository>().observeAccounts().first().first().id
            val times = List(WARM_REPEATS) {
                val mark = TimeSource.Monotonic.markNow()
                check(ServerRatesAdapter(engine, graph.koin.get<ServerRatesWriter>()).pull())
                check(engine.syncOnce().ok)
                operations.create(
                    OperationInput(
                        LocalDate(2026, 1, 1), OperationDetails.Expense(accountId, 100, null, null), null, emptySet(),
                    ),
                )
                check(engine.syncOnce().ok)
                mark.elapsedNow().inWholeMilliseconds
            }
            report("тёплая запись, медиана: ${median(times)} мс")
            report("база реплики: ${pragma(driver, "page_count") * pragma(driver, "page_size") / 1_048_576} МБ")
        } finally {
            graph.close()
        }
    }

    private fun pragma(driver: SqlDriver, name: String): Long = driver.executeQuery(
        null, "PRAGMA $name", { cursor -> cursor.next(); QueryResult.Value(cursor.getLong(0)!!) }, 0,
    ).value

    private fun inProcess(backend: ConnectorBackend, principal: ConnectorPrincipal): SyncApi {
        val unsupported = Proxy.newProxyInstance(SyncApi::class.java.classLoader, arrayOf(SyncApi::class.java)) { _, method, _ ->
            throw UnsupportedOperationException(method.name)
        } as SyncApi
        return object : SyncApi by unsupported {
            override suspend fun push(server: String, token: String, request: PushRequest) = backend.push(principal, request.records)
            override suspend fun pull(server: String, token: String, after: Long, limit: Int) = backend.pull(principal, after, limit)
            override suspend fun rates(server: String, token: String, after: Long, limit: Int) = backend.rates(principal, after, limit)
            override suspend fun family(server: String, token: String) = backend.family(principal)
        }
    }
}
