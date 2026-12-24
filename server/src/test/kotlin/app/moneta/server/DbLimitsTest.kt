package app.moneta.server

import app.moneta.server.db.Db
import app.moneta.server.db.DbLimits
import app.moneta.server.db.isDbUnavailable
import app.moneta.server.db.query
import app.moneta.server.db.update
import app.moneta.server.report.ReportPaths
import app.moneta.server.report.ReportsResponse
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.api.ApiError
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.ReportLinkResponse
import app.moneta.sync.protocol.api.SyncPaths
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.SyncRecord
import com.zaxxer.hikari.HikariDataSource
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.parameters
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonPrimitive
import org.postgresql.ds.PGSimpleDataSource
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.SQLException
import java.util.UUID
import javax.sql.DataSource
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val stamp = Hlc(1_000, 0, "devA")
private val laterStamp = Hlc(2_000, 0, "devA")
private const val PUSH_SIZE = 500
private const val FIRST_FILL_PUSHES = 10

private fun payee(n: Int, name: String = "Payee $n", t: Hlc = stamp) = SyncRecord(
    EntityType.PAYEE, UUID(0, n.toLong()).toString(), mapOf("name" to FieldValue(JsonPrimitive(name), t)), createdAt = 10, authorId = "author",
)

private suspend fun HttpClient.push(token: String, records: List<SyncRecord>): HttpResponse = post(SyncPaths.PUSH) {
    bearer(token)
    contentType(ContentType.Application.Json)
    setBody(PushRequest(records))
}

private suspend fun HttpClient.pull(token: String, after: Long = 0): PullResponse =
    get("${SyncPaths.PULL}?after=$after&limit=2000") { bearer(token) }.body()

private suspend fun HttpClient.postLinked(token: String): HttpStatusCode = post(ReportPaths.REPORTS) {
    header(ReportPaths.TOKEN_HEADER, token)
    contentType(ContentType.Application.Json)
    setBody("""{"what":"x"}""")
}.status

/**
 * База приняла commit, а ответ потерялся: после [skipCommits] обычных так теряются [loseCommits] следующих.
 * [refuseCommits] — база транзакцию отменила.
 */
private class LossyDataSource(private val real: DataSource) : DataSource by real {
    var skipCommits = 0
    var loseCommits = 0
    var refuseCommits = 0

    override fun getConnection(): Connection {
        val connection = real.connection
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Connection::class.java)) { _, method, args ->
            if (method.name == "commit" && refuseCommits > 0) {
                refuseCommits--
                connection.rollback()
                throw SQLException("refused", "08006")
            }
            val result = try {
                method.invoke(connection, *args.orEmpty())
            } catch (e: InvocationTargetException) {
                throw e.targetException
            }
            if (method.name == "commit") {
                if (skipCommits > 0) skipCommits--
                else if (loseCommits > 0) {
                    loseCommits--
                    throw SQLException("lost", "08006")
                }
            }
            result
        } as Connection
    }
}

class DbLimitsTest {
    /** Соединения без пределов: держат блокировки и готовят базу. */
    private val direct: DataSource = TestDatabase.create()
    private val opened = mutableListOf<Db>()

    private fun open(limits: DbLimits): Db =
        Db.open((direct as PGSimpleDataSource).getURL(), "postgres", "postgres", limits).also { opened += it }

    @AfterTest
    fun close() = opened.forEach { (it.dataSource as HikariDataSource).close() }

    private suspend fun <T> holding(sql: String, block: suspend () -> T): T = direct.connection.use { c ->
        c.autoCommit = false
        c.execute(sql)
        block().also { c.rollback() }
    }

    private fun Connection.execute(sql: String) {
        createStatement().use { it.execute(sql) }
    }

    private fun Connection.migrationWaits(): Boolean = createStatement().use { st ->
        st.executeQuery("select count(*) from pg_stat_activity where datname = current_database() and wait_event_type = 'Lock'")
            .use { it.next() && it.getInt(1) > 0 }
    }

    @Test
    fun `WHEN the url has its own options EXPECT the default limits on the connection anyway`() {
        // Prepare
        val url = (direct as PGSimpleDataSource).getURL()
        val db = Db.open("$url${if ('?' in url) '&' else '?'}options=-c%20statement_timeout%3D0", "postgres", "postgres").also { opened += it }

        // Do
        val settings = db.dataSource.connection.use { c ->
            c.query("select current_setting('statement_timeout'), current_setting('lock_timeout')") { it.getString(1) to it.getString(2) }.single() to
                c.networkTimeout
        }
        val actual = settings to (db.dataSource as HikariDataSource).connectionTimeout

        // Check
        val expected = (("30s" to "10s") to 45_000) to 10_000L
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the answer to the commit of a report is lost EXPECT 201 and the report with its video kept once`() = testApplication {
        // Prepare
        val lossy = LossyDataSource(direct)
        val fixture = ServerFixture(db = Db(lossy))
        application { module(fixture.deps) }
        val client = jsonClient()
        val token = client.createFamily(fixture.bootstrapSecret).token
        val link = client.post(SyncPaths.REPORT_LINK) { bearer(token) }.body<ReportLinkResponse>().token
        val video = mp4(100)
        lossy.loseCommits = 1

        // Do
        val response = client.postMultipart(ReportPaths.TOKEN_HEADER, link, """{"what":"x"}""", listOf(Clip("video/mp4", video)))
        val actual = Triple(
            response.status, client.listReports(fixture.bootstrapSecret).body<ReportsResponse>().reports.map { it.id },
            client.readVideo(fixture.bootstrapSecret, 1).body<ByteArray>().toList(),
        )

        // Check
        val expected = Triple(HttpStatusCode.Created, listOf(1L), video.toList())
        assertEquals(expected, actual)
    }

    /** Отчёт с видео по ссылке при испорченных commit; ответ, отчёты и файлы до и после повтора. */
    private fun reportTwice(spoil: LossyDataSource.() -> Unit): List<Any> {
        val lossy = LossyDataSource(direct)
        val fixture = ServerFixture(db = Db(lossy))
        val seen = mutableListOf<Any>()
        testApplication {
            application { module(fixture.deps) }
            val client = jsonClient()
            val token = client.createFamily(fixture.bootstrapSecret).token
            val link = client.post(SyncPaths.REPORT_LINK) { bearer(token) }.body<ReportLinkResponse>().token
            lossy.spoil()
            repeat(2) {
                seen += client.postMultipart(ReportPaths.TOKEN_HEADER, link, """{"what":"x"}""", listOf(Clip("video/mp4", mp4(100)))).status.value
                seen.add(fixture.filesDir.toFile().list().orEmpty().sorted())
            }
        }
        return seen
    }

    @Test
    fun `WHEN the database refuses the commit of a report EXPECT no video left and the link works again`() {
        // Do
        val actual = reportTwice { refuseCommits = 1 }

        // Check
        val expected = listOf<Any>(503, emptyList<String>(), 201, listOf("2-1"))
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the fate of a report is unknown EXPECT its video kept and the link works again`() {
        // Do
        val actual = reportTwice { loseCommits = 2 }

        // Check
        val expected = listOf<Any>(503, listOf("1-1"), 201, listOf("1-1", "2-1"))
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the code fails after a write EXPECT nothing saved`() {
        // Prepare
        val db = open(DbLimits())

        // Do
        val error = runCatching {
            db.tx { c ->
                c.update("insert into family (id, name, created_at) values (?, 'Family', now())", UUID.randomUUID())
                error("boom")
            }
        }.exceptionOrNull()
        val actual = error?.message to db.tx { c -> c.query("select count(*) from family") { it.getInt(1) }.single() }

        // Check
        val expected = "boom" to 0
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the database restarts or breaks a deadlock EXPECT it is called unavailable`() {
        // Do
        val actual = listOf("57P01", "57P02", "57P03", "40P01", "08006", "23505").filter { SQLException("x", it).isDbUnavailable() }

        // Check
        val expected = listOf("57P01", "57P02", "57P03", "40P01", "08006")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the answer to the commit of a push is lost EXPECT the repeat to change nothing`() = testApplication {
        // Prepare
        val lossy = LossyDataSource(direct)
        val fixture = ServerFixture(db = Db(lossy))
        application { module(fixture.deps) }
        val client = jsonClient()
        val token = client.createFamily(fixture.bootstrapSecret).token
        client.push(token, listOf(payee(1)))
        // Первый commit запроса — проверка токена.
        lossy.skipCommits = 1
        lossy.loseCommits = 1

        // Do
        val lost = client.push(token, listOf(payee(2))).status
        val repeated = client.push(token, listOf(payee(2))).body<PushResponse>()
        val actual = Triple(lost, repeated.accepted, client.pull(token).records.map { it.id to it.revision })

        // Check
        val expected = Triple(HttpStatusCode.ServiceUnavailable, 0, listOf(payee(1).id to 1L, payee(2).id to 2L))
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no connection is free EXPECT 503 for Claude and not a lost sign-in`() = testApplication {
        // Prepare
        val db = open(DbLimits(connection = 300.milliseconds, poolSize = 1))
        val fixture = ServerFixture(connectorUrl = CONNECTOR_URL, db = db)
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = db.dataSource.connection.use {
            listOf(
                client.post("/mcp") { bearer("token") }.status,
                client.submitForm(
                    "/oauth/token",
                    parameters { append("grant_type", "refresh_token"); append("client_id", "client"); append("refresh_token", "token") },
                ).status,
            )
        }

        // Check
        val expected = List(2) { HttpStatusCode.ServiceUnavailable }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a lock hangs in the middle of a push EXPECT 503 and nothing saved`() = testApplication {
        // Prepare
        val fixture = ServerFixture(db = open(DbLimits(lock = 300.milliseconds)))
        application { module(fixture.deps) }
        val client = jsonClient()
        val token = client.createFamily(fixture.bootstrapSecret).token
        client.push(token, listOf(payee(2)))

        // Do
        val response = holding("select 1 from sync_record for update") {
            client.push(token, listOf(payee(1), payee(2, "Edited", laterStamp)))
        }
        val actual = Triple(response.status, response.body<ApiError>(), client.pull(token).records.map { it.id to it.revision })

        // Check
        val expected = Triple(HttpStatusCode.ServiceUnavailable, ApiError(ApiErrors.INTERNAL), listOf(payee(2).id to 1L))
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a push is repeated after a hung lock EXPECT it is applied once`() = testApplication {
        // Prepare
        val fixture = ServerFixture(db = open(DbLimits(lock = 300.milliseconds)))
        application { module(fixture.deps) }
        val client = jsonClient()
        val token = client.createFamily(fixture.bootstrapSecret).token
        client.push(token, listOf(payee(2)))
        val batch = listOf(payee(1), payee(2, "Edited", laterStamp))
        holding("select 1 from sync_record for update") { client.push(token, batch) }

        // Do
        val accepted = List(2) { client.push(token, batch).body<PushResponse>().accepted }
        val actual = accepted to client.pull(token).records.map { it.id to it.revision }

        // Check
        val expected = listOf(2, 0) to listOf(payee(1).id to 2L, payee(2).id to 3L)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a statement is too slow EXPECT 503 and the repeat applied`() = testApplication {
        // Prepare
        val fixture = ServerFixture(db = open(DbLimits(statement = 500.milliseconds)))
        application { module(fixture.deps) }
        val client = jsonClient()
        val token = client.createFamily(fixture.bootstrapSecret).token
        direct.connection.use {
            it.execute("create function slow() returns trigger language plpgsql as 'begin perform pg_sleep(20); return new; end'")
            it.execute("create trigger slow before insert on sync_change for each row execute function slow()")
        }

        // Do
        val slow = client.push(token, listOf(payee(1))).status
        direct.connection.use { it.execute("drop trigger slow on sync_change") }
        val repeated = client.push(token, listOf(payee(1))).body<PushResponse>()
        val actual = Triple(slow, repeated.accepted, repeated.revision)

        // Check
        val expected = Triple(HttpStatusCode.ServiceUnavailable, 1, 1L)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no connection is free EXPECT 503 and not a revoked token`() = testApplication {
        // Prepare
        val db = open(DbLimits(connection = 300.milliseconds, poolSize = 1))
        val fixture = ServerFixture(db = db)
        application { module(fixture.deps) }
        val client = jsonClient()
        val token = client.createFamily(fixture.bootstrapSecret).token

        // Do
        val actual = db.dataSource.connection.use { client.push(token, listOf(payee(1))).status }

        // Check
        assertEquals(HttpStatusCode.ServiceUnavailable, actual)
    }

    @Test
    fun `WHEN the database goes silent EXPECT the call ends and the pool recovers`() {
        // Prepare
        val db = open(DbLimits(statement = 1.minutes, socket = 1.seconds, poolSize = 1))

        // Do
        val error = runCatching { db.tx { c -> c.query("select pg_sleep(20)::text") { it.getString(1) } } }.exceptionOrNull()
        val actual = Triple(error is SQLException, error?.isDbUnavailable(), db.tx { c -> c.query("select 1") { it.getInt(1) } })

        // Check
        val expected = Triple(true, true, listOf(1))
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a query is wrong EXPECT it is not called unavailable`() {
        // Prepare
        val db = open(DbLimits())

        // Do
        val actual = runCatching { db.tx { c -> c.query("select no_such_column") { 1 } } }.exceptionOrNull()?.isDbUnavailable()

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN a migration waits longer than the limits EXPECT the server still starts`() {
        // Prepare
        val holder = direct.connection
        holder.autoCommit = false
        holder.execute("lock table flyway_schema_history in access exclusive mode")
        val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
        var waited = false
        val release = thread(isDaemon = true) {
            while (!waited && System.nanoTime() < deadline) {
                waited = direct.connection.use { it.migrationWaits() }
                Thread.sleep(20)
            }
            // Дольше обоих пределов.
            Thread.sleep(1_000)
            holder.use { it.rollback() }
        }

        // Do
        val db = open(DbLimits(lock = 100.milliseconds, statement = 500.milliseconds))
        release.join()
        val actual = waited to db.tx { c -> c.query("select 1") { it.getInt(1) } }

        // Check
        assertEquals(true to listOf(1), actual)
    }

    @Test
    fun `WHEN a report by a link is not saved EXPECT the link works again`() = testApplication {
        // Prepare
        val fixture = ServerFixture(db = open(DbLimits(lock = 300.milliseconds)))
        application { module(fixture.deps) }
        val client = jsonClient()
        val token = client.createFamily(fixture.bootstrapSecret).token
        val link = client.post(SyncPaths.REPORT_LINK) { bearer(token) }.body<ReportLinkResponse>().token

        // Do
        val failed = holding("lock table bug_report in exclusive mode") { client.postLinked(link) }
        val actual = listOf(failed, client.postLinked(link), client.postLinked(link))

        // Check
        val expected = listOf(HttpStatusCode.ServiceUnavailable, HttpStatusCode.Created, HttpStatusCode.Forbidden)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a family uploads everything for the first time EXPECT it fits the default limits`() = testApplication {
        // Prepare
        val fixture = ServerFixture(db = open(DbLimits()))
        application { module(fixture.deps) }
        val client = jsonClient()
        val token = client.createFamily(fixture.bootstrapSecret).token

        // Do
        val statuses = List(FIRST_FILL_PUSHES) { n ->
            client.push(token, List(PUSH_SIZE) { payee(n * PUSH_SIZE + it) }).status
        }
        var pulled = 0
        var after = 0L
        do {
            val page = client.pull(token, after)
            pulled += page.records.size
            after = page.after
        } while (page.hasMore)
        val actual = statuses.toSet() to pulled

        // Check
        val expected = setOf(HttpStatusCode.OK) to FIRST_FILL_PUSHES * PUSH_SIZE
        assertEquals(expected, actual)
    }
}
