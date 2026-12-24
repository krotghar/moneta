package app.moneta.server

import app.moneta.server.auth.TokenGenerator
import app.moneta.server.db.Db
import app.moneta.server.rates.RatesSources
import app.moneta.sync.protocol.api.CreateFamilyRequest
import app.moneta.sync.protocol.api.CreateInviteResponse
import app.moneta.sync.protocol.api.JoinRequest
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.SyncHeaders
import app.moneta.sync.protocol.api.SyncPaths
import app.moneta.sync.protocol.api.SyncJson
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource
import kotlin.time.Clock
import kotlin.time.Instant

/** Один настоящий Postgres на JVM; на каждый вызов [create] — своя пустая база с миграциями. */
object TestDatabase {
    private val postgres: EmbeddedPostgres by lazy { EmbeddedPostgres.builder().start() }
    private val counter = AtomicInteger()

    fun create(): DataSource = createEmpty().also(Db::migrate)

    /** База без миграций: для проверки перехода между версиями. */
    fun createEmpty(): DataSource {
        val name = "test_${counter.incrementAndGet()}"
        postgres.postgresDatabase.connection.use { it.createStatement().execute("create database $name") }
        return postgres.getDatabase("postgres", name)
    }
}

/** Временные каталоги файлов отчётов: свой на каждую фикстуру, все удаляются при выходе JVM. */
object TestFiles {
    private val root: java.nio.file.Path by lazy {
        java.nio.file.Files.createTempDirectory("moneta-report-files").also { dir ->
            Runtime.getRuntime().addShutdownHook(Thread { dir.toFile().deleteRecursively() })
        }
    }

    fun newDir(): java.nio.file.Path = java.nio.file.Files.createTempDirectory(root, "case")
}

class TestClock(var millis: Long = 1_900_000_000_000L) : Clock {
    override fun now(): Instant = Instant.fromEpochMilliseconds(millis)
}

/** Свежая база, часы и зависимости сервера; секрет бутстрапа случайный на каждый запуск. */
class ServerFixture(
    val rates: RatesSources? = null,
    val bootstrapSecret: String = UUID.randomUUID().toString(),
    rateLimitPerMinute: Int = 1_000,
    /** `null` — форма баг-репорта выключена. */
    val reportCode: String? = UUID.randomUUID().toString(),
    val reporterName: String = "Мама",
    reportFailedAttemptsPerHour: Int = 1_000,
    reportVideoMaxBytes: Long = 50L * 1024 * 1024,
    /** Пусто — коннектор выключен. */
    connectorUrl: String = "",
    ratesEnabled: Boolean = false,
    val db: Db = Db(TestDatabase.create()),
) {
    val filesDir: java.nio.file.Path = TestFiles.newDir()
    val clock = TestClock()
    val config = ServerConfig(
        dbUrl = "unused",
        dbUser = "unused",
        dbPassword = "unused",
        bootstrapSecret = bootstrapSecret,
        ratesEnabled = ratesEnabled,
        authRateLimitPerMinute = rateLimitPerMinute,
        reportCodes = reportCode?.let { mapOf(reporterName to it) }.orEmpty(),
        reportFailedAttemptsPerHour = reportFailedAttemptsPerHour,
        reportFilesDir = filesDir.toString(),
        reportVideoMaxBytes = reportVideoMaxBytes,
        connectorUrl = connectorUrl,
    )
    val deps = ServerDeps(db, clock, config, rates, TokenGenerator(java.util.Random(1)))
}

fun io.ktor.server.testing.ApplicationTestBuilder.jsonClient(): HttpClient =
    createClient { install(ContentNegotiation) { json(SyncJson) } }

fun HttpRequestBuilder.bearer(token: String) = header(HttpHeaders.Authorization, "Bearer $token")

suspend fun HttpClient.createFamily(
    secret: String,
    memberId: String? = null,
    memberName: String = "Owner",
): SessionResponse = post(SyncPaths.FAMILIES) {
    header(SyncHeaders.BOOTSTRAP_SECRET, secret)
    contentType(ContentType.Application.Json)
    setBody(CreateFamilyRequest("Family", memberName, "Phone", memberId))
}.body()

suspend fun HttpClient.createInvite(token: String): CreateInviteResponse = post(SyncPaths.INVITES) { bearer(token) }.body()

suspend fun HttpClient.joinFamily(code: String, memberName: String = "Member"): SessionResponse = post(SyncPaths.JOIN) {
    contentType(ContentType.Application.Json)
    setBody(JoinRequest(code, memberName, "Tablet"))
}.body()
