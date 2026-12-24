package app.moneta.server

import app.moneta.server.auth.DeviceAuth
import app.moneta.server.db.query
import app.moneta.server.db.update
import app.moneta.server.oauth.ConnectorTokenVerifierKey
import app.moneta.server.oauth.RedirectUri
import app.moneta.sync.protocol.api.ConnectorLoginCodeRequest
import app.moneta.sync.protocol.api.ConnectorLoginInspectResponse
import app.moneta.sync.protocol.api.DeviceKinds
import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.SyncPaths
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.parameters
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import org.junit.jupiter.api.Timeout
import org.slf4j.LoggerFactory
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals

private const val DAY = 24 * 3_600_000L
private const val TAIL = "user_bound_custom-mcp-12345-sync_example_com"
private const val GEMINI = "https://oauth-redirect.googleusercontent.com/r/$TAIL"
private const val CLI = "http://localhost:40123/oauth/callback"

/** Все шесть адресов, которые приложение Gemini присылает в одной регистрации. */
private val GEMINI_ALL = listOf("r", "a").flatMap { path ->
    listOf("-sandbox", "-test", "").map { "https://oauth-redirect$it.googleusercontent.com/$path/$TAIL" }
}

private val WRONG_GEMINI = listOf(
    "https://oauth-redirect.googleusercontent.com/r/some-google-project",
    "https://oauth-redirect.googleusercontent.com/r/user_bound_custom-mcp-",
    "https://oauth-redirect.googleusercontent.com/r/$TAIL/more",
    "https://oauth-redirect.googleusercontent.com/r/$TAIL?x=1",
    "https://oauth-redirect.googleusercontent.com/r/$TAIL#x",
    "https://oauth-redirect.googleusercontent.com/r/$TAIL%2F..",
    "https://oauth-redirect.googleusercontent.com/x/$TAIL",
    "https://oauth-redirect.googleusercontent.com.evil.example.com/r/$TAIL",
    "https://evil.googleusercontent.com/r/$TAIL",
    "https://oauth-redirect-dev.googleusercontent.com/r/$TAIL",
    "https://user@oauth-redirect.googleusercontent.com/r/$TAIL",
    "https://oauth-redirect.googleusercontent.com:443/r/$TAIL",
    "http://oauth-redirect.googleusercontent.com/r/$TAIL",
    "https://oauth-redirect.googleusercontent.com/r/$TAIL\n",
    "http://localhost:40123/oauth/callback/",
    "http://localhost:40123/x/oauth/callback",
)

/** Вход из Gemini: чем он отличается от входа из Claude ([OAuthRoutesTest]). */
class GeminiLoginTest {

    private class Registered(val id: String, val secret: String?)

    private class Scene(
        val fixture: ServerFixture,
        val client: HttpClient,
        val owner: SessionResponse,
        private val verify: suspend (String) -> Boolean,
    ) {
        suspend fun accessWorks(token: String): Boolean = verify(token)

        suspend fun aiNames(): List<Pair<String, Boolean>> = client.get(SyncPaths.FAMILY) { bearer(owner.token) }.body<FamilyResponse>()
            .devices.filter { it.kind == DeviceKinds.AI }.map { it.name to (it.revokedAt != null) }

        suspend fun registerGemini(method: String? = "client_secret_post", uris: List<String> = GEMINI_ALL): Registered {
            val auth = method?.let { ""","token_endpoint_auth_method":"$it"""" }.orEmpty()
            val body = """{"client_name":"Google","redirect_uris":[${uris.joinToString(",") { "\"$it\"" }}]$auth}"""
            val json = client.registerRaw(body).json()
            return Registered(json.text("client_id")!!, json.text("client_secret"))
        }

        suspend fun page(client: Registered, vararg changes: Pair<String, String?>): HttpResponse =
            this.client.authorize(client.id, "redirect_uri" to GEMINI, "resource" to null, *changes)

        suspend fun phone(path: String, code: String, namesAssistant: Boolean): HttpResponse = client.post(path) {
            bearer(owner.token)
            contentType(ContentType.Application.Json)
            setBody(ConnectorLoginCodeRequest(code, namesAssistant))
        }

        suspend fun authorizationCode(registered: Registered, redirectUri: String = GEMINI, resource: String? = null): String {
            val page = page(registered, "redirect_uri" to redirectUri, "resource" to resource).loginPage()
            phone(SyncPaths.CONNECTOR_LOGIN_APPROVE, page.code, namesAssistant = true)
            return Url(client.loginStatus(page.id).json().text("redirect")!!).parameters["code"]!!
        }

        suspend fun exchange(registered: Registered, code: String, secret: String? = registered.secret, redirectUri: String = GEMINI) =
            client.exchange(registered.id, code, "redirect_uri" to redirectUri, "resource" to null, "client_secret" to secret)

        suspend fun refresh(registered: Registered, token: String, secret: String? = registered.secret): HttpResponse = client.form(
            "/oauth/token", "grant_type" to "refresh_token", "client_id" to registered.id, "refresh_token" to token, "client_secret" to secret,
        )
    }

    private fun scene(check: suspend Scene.() -> Unit) = testApplication {
        val fixture = ServerFixture(connectorUrl = CONNECTOR_URL, rateLimitPerMinute = 1_000)
        lateinit var verify: suspend (String) -> Boolean
        application {
            module(fixture.deps)
            val verifier = attributes[ConnectorTokenVerifierKey]
            verify = { verifier.verify(it) != null }
        }
        val client = oauthClient()
        Scene(fixture, client, client.createFamily(fixture.bootstrapSecret), verify).check()
    }

    // Кого впускаем

    @Test
    fun `WHEN the callback only looks like Gemini EXPECT it is not allowed`() {
        // Do
        val actual = WRONG_GEMINI.filter { RedirectUri.parse(it) != null }

        // Check
        val expected = emptyList<String>()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Gemini registers all its addresses EXPECT a secret kept only as a hash`() = scene {
        // Do
        val registered = registerGemini()
        val stored = fixture.db.tx { c -> c.query("select t::text, secret_hash is null from oauth_client t") { it.getString(1) to it.getBoolean(2) } }
        val hex = registered.secret!!.toByteArray().joinToString("") { "%02x".format(it) }
        val actual = Triple(stored.size, stored.single().second, stored.single().first.let { registered.secret in it || hex in it })

        // Check
        val expected = Triple(1, false, false)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN clients ask for a secret EXPECT only the Gemini app gets it`() = scene {
        // Do
        val actual = listOf(
            registerGemini("client_secret_basic"), registerGemini(method = null), registerGemini("none"),
            registerGemini(uris = listOf(CLI)), registerGemini(uris = listOf(CLAUDE_CALLBACK)),
        ).map { it.secret != null }

        // Check
        val expected = listOf(true, true, false, false, false)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one registration mixes assistants or asks for unknown authentication EXPECT a refusal`() = scene {
        // Do
        val actual = listOf(
            """{"redirect_uris":["$GEMINI","$CLAUDE_CALLBACK"]}""",
            """{"redirect_uris":["$GEMINI","$CLI"]}""",
            """{"redirect_uris":["http://localhost/callback","$CLI"]}""",
            """{"redirect_uris":["$GEMINI"],"token_endpoint_auth_method":"private_key_jwt"}""",
        ).map { client.registerRaw(it).oauthError() }

        // Check
        val expected = List(3) { 400 to "invalid_redirect_uri" } + (400 to "invalid_client_metadata")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the login goes to a test address of Google EXPECT an error page without a redirect`() = scene {
        // Prepare
        val registered = registerGemini()

        // Do
        val actual = GEMINI_ALL.map { page(registered, "redirect_uri" to it).status.value }

        // Check
        val expected = listOf(400, 400, 200, 400, 400, 200)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Gemini names a resource EXPECT only ours or none accepted`() = scene {
        // Prepare
        val registered = registerGemini()

        // Do
        val actual = listOf(null, CONNECTOR_URL, "https://other.example.com/mcp", "").map { page(registered, "resource" to it).status.value }

        // Check
        val expected = listOf(200, 200, 302, 302)
        assertEquals(expected, actual)
    }

    // Телефон

    @Test
    fun `WHEN the phone looks at the code EXPECT the assistant and the recipient by the callback address`() = scene {
        // Prepare
        val gemini = page(registerGemini()).loginPage().code
        val cli = registerGemini(uris = listOf(CLI)).let { page(it, "redirect_uri" to CLI, "resource" to CONNECTOR_URL).loginPage().code }
        val claude = client.authorize(client.registerClient()).loginPage().code

        // Do
        val actual = listOf(gemini, cli, claude).map { code ->
            phone(SyncPaths.CONNECTOR_LOGIN_INSPECT, code, namesAssistant = true).body<ConnectorLoginInspectResponse>()
                .let { listOf(it.clientName, it.redirectHost, it.assistant, it.recipient) }
        }

        // Check
        val expected = listOf(
            listOf("Gemini", "oauth-redirect.googleusercontent.com", "Gemini", "Google"),
            listOf("Gemini CLI", "localhost", "Gemini", "Google"),
            listOf("Claude", "claude.ai", "Claude", "Anthropic"),
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an old app enters the Gemini code EXPECT a refusal, a hint on the page and the code still valid`() = scene {
        // Prepare
        val page = page(registerGemini()).loginPage()
        suspend fun hint() = client.loginStatus(page.id).json().let { it.text("status") to it.text("outdatedApp") }
        val before = hint()

        // Do
        val refused = listOf(SyncPaths.CONNECTOR_LOGIN_INSPECT, SyncPaths.CONNECTOR_LOGIN_APPROVE)
            .map { phone(it, page.code, namesAssistant = false).status.value }
        val after = hint()
        val updated = phone(SyncPaths.CONNECTOR_LOGIN_APPROVE, page.code, namesAssistant = true).status.value
        val actual = listOf(before, refused, after, updated, hint().first)

        // Check
        val expected = listOf<Any>("pending" to null, listOf(426, 426), "pending" to "true", 204, "approved")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an old app enters the Claude code EXPECT it works as before`() = scene {
        // Prepare
        val code = client.authorize(client.registerClient()).loginPage().code

        // Do
        val actual = listOf(SyncPaths.CONNECTOR_LOGIN_INSPECT, SyncPaths.CONNECTOR_LOGIN_APPROVE)
            .map { phone(it, code, namesAssistant = false).status.value }

        // Check
        val expected = listOf(200, 204)
        assertEquals(expected, actual)
    }

    // Токены

    @Test
    fun `WHEN Gemini signs in EXPECT a Gemini device and working access`() = scene {
        // Prepare
        val registered = registerGemini()

        // Do
        val tokens = exchange(registered, authorizationCode(registered)).tokens()
        val actual = accessWorks(tokens.access) to aiNames()

        // Check
        val expected = true to listOf("Gemini" to false)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the secret is wrong or missing EXPECT invalid_client and neither the code nor the token spent`() = scene {
        // Prepare
        val registered = registerGemini()
        val code = authorizationCode(registered)

        // Do
        val exchanges = listOf("mcs_wrong", null).map { exchange(registered, code, secret = it).oauthError() }
        val tokens = exchange(registered, code).tokens()
        val refreshes = listOf("mcs_wrong", null).map { refresh(registered, tokens.refresh, secret = it).oauthError() }
        val actual = Triple(exchanges, refreshes, refresh(registered, tokens.refresh).status.value)

        // Check
        val refused = List(2) { 401 to "invalid_client" }
        val expected = Triple(refused, refused, 200)
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN a stranger presents the Gemini code EXPECT neither the login nor the connected device harmed`() = scene {
        // Prepare
        val registered = registerGemini()
        val code = authorizationCode(registered)
        val publicClient = client.registerClient()
        val otherGemini = registerGemini()
        suspend fun strangers() = listOf(null to null, "mcid_unknown" to null, publicClient to null, otherGemini.id to otherGemini.secret).map { (id, secret) ->
            client.form(
                "/oauth/token", "grant_type" to "authorization_code", "client_id" to id, "code" to code,
                "redirect_uri" to GEMINI, "code_verifier" to VERIFIER, "client_secret" to secret,
            ).oauthError()
        }

        // Do
        val before = strangers()
        val tokens = exchange(registered, code).tokens()
        val after = strangers()
        val actual = listOf(before, after, accessWorks(tokens.access), aiNames())

        // Check
        val refused = List(2) { 401 to "invalid_client" } + List(2) { 400 to "invalid_grant" }
        val expected = listOf(refused, refused, true, listOf("Gemini" to false))
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN Gemini itself repeats the used code EXPECT its device revoked`() = scene {
        // Prepare
        val registered = registerGemini()
        val code = authorizationCode(registered)
        val tokens = exchange(registered, code).tokens()

        // Do
        val actual = exchange(registered, code).oauthError() to accessWorks(tokens.access)

        // Check
        val expected = (400 to "invalid_grant") to false
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN the secret comes in the Basic header EXPECT it accepted, but not together with the form`() = scene {
        // Prepare
        val registered = registerGemini("client_secret_basic")
        val tokens = exchange(registered, authorizationCode(registered)).tokens()
        suspend fun refresh(credentials: String, formSecret: String? = null) = client.submitForm(
            "/oauth/token",
            parameters {
                append("grant_type", "refresh_token")
                append("refresh_token", tokens.refresh)
                formSecret?.let { append("client_secret", it) }
            },
        ) { header(HttpHeaders.Authorization, "Basic " + Base64.getEncoder().encodeToString(credentials.toByteArray())) }

        // Do
        val responses = listOf(
            refresh("${registered.id}:${registered.secret}"), refresh("${registered.id}:wrong"), refresh("broken"),
            refresh("${registered.id}:${registered.secret}", formSecret = registered.secret),
        )
        val actual = responses.map { it.status.value to (it.headers[HttpHeaders.WWWAuthenticate] != null) }

        // Check
        val expected = listOf(200 to false, 401 to true, 401 to true, 401 to true)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Gemini refreshes EXPECT the same refresh token with a longer life`() = scene {
        // Prepare
        val registered = registerGemini()
        val first = exchange(registered, authorizationCode(registered)).tokens()

        // Do
        val refreshed = List(3) {
            fixture.clock.millis += 80 * DAY
            refresh(registered, first.refresh).tokens()
        }
        val actual = Triple(refreshed.map { it.refresh }.toSet(), refreshed.map { it.access }.toSet().size, accessWorks(refreshed.last().access))

        // Check
        val expected = Triple(setOf(first.refresh), 3, true)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Gemini refreshes in parallel EXPECT every access works and the device stays`() = scene {
        // Prepare
        val registered = registerGemini()
        val tokens = exchange(registered, authorizationCode(registered)).tokens()

        // Do
        val pairs = coroutineScope { List(6) { async(Dispatchers.IO) { refresh(registered, tokens.refresh) } }.awaitAll() }.map { it.tokens() }
        val actual = pairs.map { accessWorks(it.access) } to aiNames()

        // Check
        val expected = List(6) { true } to listOf("Gemini" to false)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Gemini was idle for 90 days or its phone is revoked EXPECT the refresh token dead`() = scene {
        // Do
        val idle = registerGemini().let { registered ->
            val tokens = exchange(registered, authorizationCode(registered)).tokens()
            fixture.clock.millis += DeviceAuth.AI_IDLE_MILLIS
            refresh(registered, tokens.refresh).oauthError()
        }
        val revoked = registerGemini().let { registered ->
            val tokens = exchange(registered, authorizationCode(registered)).tokens()
            val device = client.get(SyncPaths.FAMILY) { bearer(owner.token) }.body<FamilyResponse>()
                .devices.single { it.kind == DeviceKinds.AI && it.revokedAt == null }
            client.delete(SyncPaths.device(device.id)) { bearer(owner.token) }
            refresh(registered, tokens.refresh).oauthError() to accessWorks(tokens.access)
        }
        val actual = idle to revoked

        // Check
        val expected = (400 to "invalid_grant") to ((400 to "invalid_grant") to false)
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN Gemini disconnects EXPECT its device revoked only with the right secret`() = scene {
        // Prepare
        val registered = registerGemini()
        val tokens = exchange(registered, authorizationCode(registered)).tokens()
        suspend fun revoke(secret: String?) = client.form(
            "/oauth/revoke", "client_id" to registered.id, "client_secret" to secret, "token" to tokens.refresh, "token_type_hint" to "refresh_token",
        ).status.value

        // Do
        val wrong = listOf(revoke("mcs_wrong"), revoke(null)) to aiNames()
        val actual = Triple(wrong, revoke(registered.secret), aiNames())

        // Check
        val expected = Triple(listOf(401, 401) to listOf("Gemini" to false), 200, listOf("Gemini" to true))
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN the credentials of a revocation cannot be read EXPECT 401, not a silent success`() = scene {
        // Prepare
        val registered = registerGemini()
        val tokens = exchange(registered, authorizationCode(registered)).tokens()

        // Do
        val basic = "Basic " + Base64.getEncoder().encodeToString("${registered.id}:${registered.secret}".toByteArray())
        val actual = listOf(basic to registered.secret, "Basic %%%" to null, null to registered.secret).map { (header, secret) ->
            client.submitForm(
                "/oauth/revoke",
                parameters {
                    append("token", tokens.refresh)
                    secret?.let { append("client_secret", it) }
                },
            ) { header?.let { header(HttpHeaders.Authorization, it) } }.status.value
        }

        // Check
        val expected = List(3) { 401 }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the connector moved or the resource is foreign EXPECT the Gemini refresh refused`() = scene {
        // Prepare
        val registered = registerGemini()
        val tokens = exchange(registered, authorizationCode(registered)).tokens()

        // Do
        val foreign = client.form(
            "/oauth/token", "grant_type" to "refresh_token", "client_id" to registered.id, "client_secret" to registered.secret,
            "refresh_token" to tokens.refresh, "resource" to "https://other.example.com/mcp",
        ).oauthError()
        fixture.db.tx { c -> c.update("update oauth_token set resource = 'https://old.example.com/mcp'") }
        val actual = foreign to refresh(registered, tokens.refresh).oauthError()

        // Check
        val expected = (400 to "invalid_target") to (400 to "invalid_grant")
        assertEquals(expected, actual)
    }

    @Test
    @Timeout(120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `WHEN Gemini is revoked together with its refresh EXPECT it is dead whatever came first`() = scene {
        // Do
        val actual = List(12) { round ->
            val registered = registerGemini()
            val tokens = exchange(registered, authorizationCode(registered)).tokens()
            val device = client.get(SyncPaths.FAMILY) { bearer(owner.token) }.body<FamilyResponse>()
                .devices.single { it.kind == DeviceKinds.AI && it.revokedAt == null }
            val refreshed = coroutineScope {
                val refreshing = async(Dispatchers.IO) { delay(maxOf(0, round % 5 - 2).toLong()); refresh(registered, tokens.refresh) }
                val revoking = async(Dispatchers.IO) {
                    delay(maxOf(0, 2 - round % 5).toLong())
                    client.delete(SyncPaths.device(device.id)) { bearer(owner.token) }
                }
                revoking.await()
                refreshing.await()
            }
            val access = if (refreshed.status.value == 200) refreshed.tokens().access else tokens.access
            accessWorks(access) to refresh(registered, tokens.refresh).status.value
        }.toSet()

        // Check
        val expected = setOf(false to 400)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Gemini CLI refreshes EXPECT a new token each time, as for Claude`() = scene {
        // Prepare
        val registered = registerGemini(uris = listOf(CLI))
        val code = authorizationCode(registered, CLI, CONNECTOR_URL)
        val first = exchange(registered, code, redirectUri = CLI).tokens()

        // Do
        val second = refresh(registered, first.refresh).tokens()
        val actual = (first.refresh == second.refresh) to aiNames()

        // Check
        val expected = false to listOf("Gemini CLI" to false)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Gemini signs in and refreshes EXPECT no secret in the log`() = scene {
        // Prepare
        val root = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        root.addAppender(appender)

        // Do
        val registered = registerGemini()
        val code = authorizationCode(registered)
        val tokens = exchange(registered, code).tokens()
        val refreshed = refresh(registered, tokens.refresh).tokens()
        refresh(registered, tokens.refresh, secret = "mcs_wrong")
        root.detachAppender(appender)
        val lines = appender.list.toList().map { it.formattedMessage + it.throwableProxy?.message.orEmpty() }
        val leaked = listOf(registered.secret!!, "mcs_wrong", code, tokens.access, tokens.refresh, refreshed.access, TAIL)
            .filter { secret -> lines.any { secret in it } }
        val actual = lines.any { "/oauth/token" in it } to leaked

        // Check
        val expected = true to emptyList<String>()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the page is open for Gemini EXPECT it speaks about Gemini`() = scene {
        // Do
        val html = page(registerGemini()).bodyAsText()
        val actual = listOf("Подключение Gemini", "«Подключить Claude или Gemini»", "а не из Gemini", "oauth-redirect.googleusercontent.com")
            .filterNot { it in html }

        // Check
        val expected = emptyList<String>()
        assertEquals(expected, actual)
    }
}
