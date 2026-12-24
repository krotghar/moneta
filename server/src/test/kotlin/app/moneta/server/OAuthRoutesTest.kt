package app.moneta.server

import app.moneta.server.auth.CodeLogins
import app.moneta.server.auth.DeviceAuth
import app.moneta.server.db.query
import app.moneta.server.db.update
import app.moneta.server.oauth.OAUTH_BODY_LIMIT_BYTES
import app.moneta.server.oauth.OAUTH_LOGIN_LIMIT
import app.moneta.server.oauth.OAUTH_STATUS_LIMIT
import app.moneta.server.oauth.ConnectorTokenVerifierKey
import app.moneta.server.oauth.OAUTH_REGISTER_LIMIT
import app.moneta.server.oauth.OAUTH_TOKEN_LIMIT
import app.moneta.server.oauth.OAuthAddresses
import app.moneta.server.oauth.OAuthStore
import app.moneta.server.oauth.RedirectUri
import app.moneta.server.oauth.escapeHtml
import app.moneta.sync.protocol.api.ConnectorLoginInspectResponse
import app.moneta.sync.protocol.api.CreateInviteResponse
import app.moneta.sync.protocol.api.DeviceKinds
import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.SyncHeaders
import app.moneta.sync.protocol.api.SyncPaths
import app.moneta.sync.protocol.api.WebLoginCodeRequest
import app.moneta.sync.protocol.api.WebLoginStartRequest
import app.moneta.sync.protocol.api.WebLoginStartResponse
import app.moneta.sync.protocol.api.WebLoginStatusResponse
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.http.contentType
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.testing.testApplication
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Timeout
import org.slf4j.LoggerFactory
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

private const val DAY = 24L * 3_600_000
private const val RACES = 60
private const val LOOPBACK = "http://localhost:51234/callback"

private val WRONG_REDIRECTS = listOf(
    "https://evil.example.com/api/mcp/auth_callback",
    "https://claude.ai.example.com/api/mcp/auth_callback",
    "https://claude.ai/api/mcp/auth_callback/",
    "https://claude.ai/api/mcp/auth_callback?a=1",
    "https://claude.ai/api/mcp/auth_callback#x",
    "https://claude.ai:443/api/mcp/auth_callback",
    "https://CLAUDE.ai/api/mcp/auth_callback",
    "https://user@claude.ai/api/mcp/auth_callback",
    "http://claude.ai/api/mcp/auth_callback",
    "https://localhost/callback",
    "http://localhost:0/callback",
    "http://localhost:65536/callback",
    "http://localhost:080/callback",
    "http://localhost/callback/",
    "http://localhost/callback\n",
    "http://localhost/other",
    "http://localhost/callback?x=1",
    "http://localhost@evil.example.com/callback",
    "http://localhost.example.com/callback",
    "http://127.0.0.2/callback",
    "javascript:alert(1)",
    "",
)

class OAuthRoutesTest {

    private class Scene(
        val fixture: ServerFixture,
        val client: HttpClient,
        val owner: SessionResponse,
        private val verify: suspend (String) -> Boolean,
    ) {
        suspend fun accessWorks(token: String): Boolean = verify(token)

        suspend fun family(): FamilyResponse = client.get(SyncPaths.FAMILY) { bearer(owner.token) }.body()

        suspend fun aiDevices() = family().devices.filter { it.kind == DeviceKinds.AI }

        suspend fun webLogin(): WebLoginStartResponse = client.post(SyncPaths.WEB_LOGIN) {
            contentType(ContentType.Application.Json)
            setBody(WebLoginStartRequest("Chrome"))
        }.body()

        suspend fun approveWeb(code: String): HttpResponse = client.post(SyncPaths.WEB_LOGIN_APPROVE) {
            bearer(owner.token)
            contentType(ContentType.Application.Json)
            setBody(WebLoginCodeRequest(code))
        }
    }

    /** [manyAddresses] — каждый запрос с нового адреса: повторы гонок не упираются в лимиты. */
    private fun scene(
        rateLimitPerMinute: Int = 1_000,
        manyAddresses: Boolean = false,
        check: suspend Scene.() -> Unit,
    ) = testApplication {
        val fixture = ServerFixture(connectorUrl = CONNECTOR_URL, rateLimitPerMinute = rateLimitPerMinute)
        lateinit var verify: suspend (String) -> Boolean
        application {
            module(fixture.deps)
            val verifier = attributes[ConnectorTokenVerifierKey]
            verify = { verifier.verify(it) != null }
        }
        val address = AtomicInteger()
        val client = oauthClient().config {
            if (manyAddresses) {
                defaultRequest {
                    val n = address.incrementAndGet()
                    header(HttpHeaders.XForwardedFor, "10.${n / 65_536}.${n / 256 % 256}.${n % 256}")
                }
            }
        }
        val owner = client.createFamily(fixture.bootstrapSecret)
        Scene(fixture, client, owner, verify).check()
    }

    // Включение и метаданные

    @Test
    fun `WHEN the connector is off EXPECT 404 on every path`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = oauthClient()
        val owner = client.createFamily(fixture.bootstrapSecret)

        // Do
        val actual = listOf(
            client.get("/.well-known/oauth-protected-resource/mcp"),
            client.get("/.well-known/oauth-protected-resource"),
            client.get("/.well-known/oauth-authorization-server"),
            client.registerRaw("""{"redirect_uris":["$CLAUDE_CALLBACK"]}"""),
            client.authorize("any"),
            client.loginStatus("any"),
            client.form("/oauth/token", "grant_type" to "refresh_token"),
            client.form("/oauth/revoke", "token" to "any"),
            client.inspectConnector(owner.token, "ABCDEF"),
            client.approveConnector(owner.token, "ABCDEF"),
        ).map { it.status.value }

        // Check
        val expected = List(10) { 404 }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Host and forwarded headers are forged EXPECT the resource metadata of the configured address`() = scene {
        // Do
        val actual = listOf("/.well-known/oauth-protected-resource/mcp", "/.well-known/oauth-protected-resource").map { path ->
            client.get(path) {
                header(HttpHeaders.Host, "evil.example.com")
                header("X-Forwarded-Host", "evil.example.com")
                header("X-Forwarded-Proto", "http")
            }.json()
        }

        // Check
        val expected = Json.parseToJsonElement(
            """{"resource":"$CONNECTOR_URL","authorization_servers":["$ISSUER"],"bearer_methods_supported":["header"],"resource_name":"moneta"}""",
        )
        assertEquals(listOf(expected, expected), actual)
    }

    @Test
    fun `WHEN Host is forged EXPECT the server metadata of the configured address`() = scene {
        // Do
        val actual = client.get("/.well-known/oauth-authorization-server") { header(HttpHeaders.Host, "evil.example.com") }.json()

        // Check
        val expected = Json.parseToJsonElement(
            """{"issuer":"$ISSUER","authorization_endpoint":"$ISSUER/oauth/authorize","token_endpoint":"$ISSUER/oauth/token",
               "registration_endpoint":"$ISSUER/oauth/register","revocation_endpoint":"$ISSUER/oauth/revoke",
               "response_types_supported":["code"],"grant_types_supported":["authorization_code","refresh_token"],
               "token_endpoint_auth_methods_supported":["none","client_secret_post","client_secret_basic"],
               "revocation_endpoint_auth_methods_supported":["none","client_secret_post","client_secret_basic"],
               "code_challenge_methods_supported":["S256"],"scopes_supported":["offline_access"],
               "authorization_response_iss_parameter_supported":true}""",
        )
        assertEquals(expected, actual)
    }

    // Регистрация

    @Test
    fun `WHEN Claude registers EXPECT a client without a secret`() = scene {
        // Do
        val response = client.registerRaw(
            """{"client_name":"Claude","redirect_uris":["$CLAUDE_CALLBACK"],"grant_types":["authorization_code","refresh_token"],
               "response_types":["code"],"token_endpoint_auth_method":"client_secret_post","software_id":{"any":1}}""",
        )
        val body = response.json()
        val actual = response.status.value to body.filterKeys { it != "client_id" }

        // Check
        val expected = 201 to Json.parseToJsonElement(
            """{"client_id_issued_at":${fixture.clock.millis / 1_000},"redirect_uris":["$CLAUDE_CALLBACK"],
               "token_endpoint_auth_method":"none","grant_types":["authorization_code","refresh_token"],"response_types":["code"]}""",
        )
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN a redirect address is not exactly from the list EXPECT it is not parsed`() {
        // Do
        val actual = WRONG_REDIRECTS.filter { RedirectUri.parse(it) != null }

        // Check
        val expected = emptyList<String>()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN redirect addresses are wrong EXPECT invalid_redirect_uri`() = scene {
        // Do
        val actual = listOf(
            """{"redirect_uris":["https://evil.example.com/callback"]}""",
            """{"redirect_uris":["$CLAUDE_CALLBACK","https://evil.example.com/callback"]}""",
            """{"redirect_uris":[]}""",
            """{"redirect_uris":[1]}""",
            """{"redirect_uris":"$CLAUDE_CALLBACK"}""",
            """{}""",
            """{"redirect_uris":[${List(11) { "\"$CLAUDE_CALLBACK\"" }.joinToString()}]}""",
        ).map { client.registerRaw(it).oauthError() }

        // Check
        val expected = List(7) { 400 to "invalid_redirect_uri" }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the registration body is broken or asks for another flow EXPECT invalid_client_metadata`() = scene {
        // Do
        val actual = listOf(
            "{not json",
            "[]",
            "",
            """{"redirect_uris":["$CLAUDE_CALLBACK"],"grant_types":["client_credentials"]}""",
            """{"redirect_uris":["$CLAUDE_CALLBACK"],"grant_types":"authorization_code"}""",
            """{"redirect_uris":["$CLAUDE_CALLBACK"],"response_types":["token"]}""",
        ).map { client.registerRaw(it).oauthError() }

        // Check
        val expected = List(6) { 400 to "invalid_client_metadata" }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are too many unused clients EXPECT the oldest gives way to the new one`() = scene {
        // Prepare
        fixture.db.tx { c ->
            c.query(
                """insert into oauth_client (id, redirect_uris, created_at)
                   select 'c' || n, array['$CLAUDE_CALLBACK'], ?::timestamptz + n * interval '1 second'
                   from generate_series(1, 1000) n returning 1""",
                ts(fixture.clock.millis - 3_600_000),
            ) { 1 }
        }

        // Do
        val fresh = client.registerClient()
        val actual = fixture.db.tx { c ->
            c.query("select count(*), bool_or(id = 'c1'), bool_or(id = 'c2'), bool_or(id = ?) from oauth_client", fresh) {
                listOf(it.getLong(1), it.getBoolean(2), it.getBoolean(3), it.getBoolean(4))
            }.single()
        }

        // Check
        val expected = listOf<Any>(1_000L, false, true, true)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a day passed EXPECT only the client that never signed in is deleted`() = scene {
        // Prepare
        val used = client.connectClaude(owner.token).clientId
        client.registerClient()
        fixture.clock.millis += OAuthStore.UNUSED_CLIENT_TTL_MILLIS

        // Do
        val fresh = client.registerClient()
        val actual = fixture.db.tx { c -> c.query("select id from oauth_client") { it.getString(1) } }.toSet()

        // Check
        val expected = setOf(used, fresh)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN clients are evicted EXPECT the one with an open page to survive for 15 minutes`() = scene {
        // Prepare
        val opened = client.registerClient()
        client.authorize(opened)
        fun fill() = fixture.db.tx { c ->
            c.query(
                """insert into oauth_client (id, redirect_uris, created_at)
                   select gen_random_uuid()::text, array['$CLAUDE_CALLBACK'], ? from generate_series(1, 1000) returning 1""",
                ts(fixture.clock.millis),
            ) { 1 }
        }
        fun survives() = fixture.db.tx { c -> c.query("select 1 from oauth_client where id = ?", opened) { 1 }.isNotEmpty() }

        // Do
        fixture.clock.millis += OAuthStore.OPENED_CLIENT_GUARD_MILLIS - 1
        fill()
        client.registerClient()
        val before = survives()
        fixture.clock.millis += 1
        client.registerClient()
        val actual = before to survives()

        // Check
        val expected = true to false
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a thousand clients have open pages EXPECT a new client is not evicted`() = scene {
        // Prepare
        fixture.db.tx { c ->
            c.query(
                """insert into oauth_client (id, redirect_uris, created_at, opened_at)
                   select gen_random_uuid()::text, array['$CLAUDE_CALLBACK'], now, now
                   from (select ?::timestamptz as now) t, generate_series(1, 1000) returning 1""",
                ts(fixture.clock.millis),
            ) { 1 }
        }
        val fresh = client.registerClient()

        // Do
        client.registerClient()
        val actual = client.authorize(fresh).status

        // Check
        assertEquals(HttpStatusCode.OK, actual)
    }

    @Test
    fun `WHEN a day old client has an open page EXPECT it can still finish the login`() = scene {
        // Prepare
        val clientId = client.registerClient()
        fixture.clock.millis += OAuthStore.UNUSED_CLIENT_TTL_MILLIS
        val page = client.authorize(clientId).loginPage()
        client.registerClient()
        client.approveConnector(owner.token, page.code)
        val code = Url(client.loginStatus(page.id).json().text("redirect")!!).parameters["code"]!!

        // Do
        val actual = client.exchange(clientId, code).status

        // Check
        assertEquals(HttpStatusCode.OK, actual)
    }

    // Страница авторизации

    @Test
    fun `WHEN the client or its redirect address is wrong EXPECT an error page without a redirect`() = scene {
        // Prepare
        val clientId = client.registerClient()

        // Do
        val responses = listOf(
            client.authorize("mcid_unknown"),
            client.authorize(clientId, "client_id" to null),
            client.authorize(clientId, "client_id" to "a\u0000b"),
            client.authorize(clientId, "redirect_uri" to null),
            client.authorize(clientId, "redirect_uri" to "https://evil.example.com/callback"),
            client.authorize(clientId, "redirect_uri" to "https://claude.com/api/mcp/auth_callback"),
            client.authorize(clientId, "redirect_uri" to LOOPBACK),
            client.get("/oauth/authorize?client_id=$clientId&redirect_uri=$CLAUDE_CALLBACK&redirect_uri=$CLAUDE_CALLBACK"),
        )
        val actual = responses.map { Triple(it.status.value, it.headers[LOCATION], it.headers["X-Frame-Options"]) }

        // Check
        val expected = List(8) { Triple(400, null, "DENY") }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rest of the request is wrong EXPECT the error goes back to Claude with state and iss`() = scene {
        // Prepare
        val clientId = client.registerClient()

        // Do
        val actual = listOf(
            client.authorize(clientId, "response_type" to "token"),
            client.authorize(clientId, "response_type" to null),
            client.authorize(clientId, "code_challenge" to null),
            client.authorize(clientId, "code_challenge" to CHALLENGE.dropLast(1)),
            client.authorize(clientId, "code_challenge" to CHALLENGE.dropLast(1) + "+"),
            client.authorize(clientId, "code_challenge_method" to "plain"),
            client.authorize(clientId, "code_challenge_method" to null),
            client.authorize(clientId, "resource" to null),
            client.authorize(clientId, "resource" to "https://other.example.com/mcp"),
        ).map { it.status.value to it.headers[LOCATION] }

        // Check
        val expected = listOf(
            "unsupported_response_type", "unsupported_response_type", "invalid_request", "invalid_request", "invalid_request",
            "invalid_request", "invalid_request", "invalid_target", "invalid_target",
        ).map { 302 to "$CLAUDE_CALLBACK?error=$it&state=st%26ate%201&iss=https%3A%2F%2Fsync.example.com" }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a parameter is repeated or state is too long EXPECT invalid_request`() = scene {
        // Prepare
        val clientId = client.registerClient()
        val query = "client_id=$clientId&redirect_uri=$CLAUDE_CALLBACK&response_type=code&code_challenge=$CHALLENGE" +
            "&code_challenge_method=S256&resource=$CONNECTOR_URL"

        // Do
        val actual = listOf("&resource=$CONNECTOR_URL", "&scope=a&scope=b", "&state=a&state=b", "&state=" + "a".repeat(3_001))
            .map { Url(client.get("/oauth/authorize?$query$it").headers[LOCATION]!!).parameters["error"] }

        // Check
        val expected = List<String?>(4) { "invalid_request" }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN resource differs only in case and default port EXPECT the same resource`() {
        // Prepare
        val addresses = OAuthAddresses(CONNECTOR_URL)

        // Do
        val actual = listOf(
            "HTTPS://Sync.Example.com:443/mcp", "https://sync.example.com/MCP", "https://sync.example.com/mcp/",
            "https://sync.example.com:8443/mcp", "http://sync.example.com/mcp", "https://sync.example.com/mcp?a", "https://sync.example.com/mcp#",
            "https://u@sync.example.com/mcp", "not a url", "",
        ).map(addresses::isResource)

        // Check
        val expected = listOf(true) + List(9) { false }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Claude Code comes back on another port EXPECT the login page`() = scene {
        // Prepare
        val clientId = client.registerClient("http://localhost/callback")

        // Do
        val actual = listOf(LOOPBACK, "http://127.0.0.1:51234/callback", "http://[::1]:51234/callback")
            .map { client.authorize(clientId, "redirect_uri" to it).status.value }

        // Check
        val expected = listOf(200, 400, 400)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the login page opens EXPECT strict headers with the nonce of the page`() = scene {
        // Do
        val response = client.authorize(client.registerClient())
        val nonce = Regex("<script nonce=\"([^\"]+)\">").find(response.bodyAsText())!!.groupValues[1]
        val actual = listOf("Content-Security-Policy", "X-Frame-Options", "Referrer-Policy", "X-Content-Type-Options", "Cache-Control", "Content-Type")
            .map { response.headers[it] }

        // Check
        val expected = listOf<String?>(
            "default-src 'none'; style-src 'nonce-$nonce'; script-src 'nonce-$nonce'; img-src data:; connect-src 'self'; " +
                "base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
            "DENY", "no-referrer", "nosniff", "no-store", "text/html; charset=UTF-8",
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the page opens twice EXPECT another nonce`() = scene {
        // Prepare
        val clientId = client.registerClient()
        val first = client.authorize(clientId).headers["Content-Security-Policy"]

        // Do
        val actual = client.authorize(clientId).headers["Content-Security-Policy"]

        // Check
        assertNotEquals(first, actual)
    }

    @Test
    fun `WHEN the request carries markup EXPECT none of it on the page`() = scene {
        // Prepare
        val clientId = client.registerClient()
        val markup = "\"><script>evil()</script>"

        // Do
        val actual = listOf(
            client.authorize(clientId, "state" to markup, "scope" to markup),
            client.authorize(clientId, "redirect_uri" to markup),
        ).map { "evil" in it.bodyAsText() }

        // Check
        val expected = listOf(false, false)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text is put into html EXPECT markup escaped`() {
        // Do
        val actual = escapeHtml("<a href=\"x\" id='y'>&")

        // Check
        val expected = "&lt;a href=&quot;x&quot; id=&#39;y&#39;&gt;&amp;"
        assertEquals(expected, actual)
    }

    // Подтверждение телефоном

    @Test
    fun `WHEN the phone inspects the code EXPECT the name chosen by the server`() = scene {
        // Prepare
        val web = client.authorize(client.registerClient()).loginPage()
        val code = client.authorize(client.registerClient(LOOPBACK), "redirect_uri" to LOOPBACK).loginPage()

        // Do
        val actual = listOf(web, code).map { client.inspectConnector(owner.token, it.code).body<ConnectorLoginInspectResponse>() }

        // Check
        val expiresAt = fixture.clock.millis + CodeLogins.TTL_MILLIS
        val expected = listOf(
            ConnectorLoginInspectResponse("Claude", "claude.ai", expiresAt),
            ConnectorLoginInspectResponse("Claude Code", "localhost", expiresAt),
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nobody approved yet EXPECT pending`() = scene {
        // Prepare
        val page = client.authorize(client.registerClient()).loginPage()

        // Do
        val actual = client.loginStatus(page.id).bodyAsText()

        // Check
        val expected = """{"status":"pending"}"""
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the phone approves EXPECT the page gets the way back once`() = scene {
        // Prepare
        val page = client.authorize(client.registerClient()).loginPage()
        client.approveConnector(owner.token, page.code)

        // Do
        val redirect = client.loginStatus(page.id).json().text("redirect")!!
        val actual = redirect.replace(Regex("code=mcc_[A-Za-z0-9_-]{43}"), "code=*") to client.loginStatus(page.id).status.value

        // Check
        val expected = "$CLAUDE_CALLBACK?code=*&state=st%26ate%201&iss=https%3A%2F%2Fsync.example.com" to 404
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the page code expired EXPECT 404 for the page and the phone`() = scene {
        // Prepare
        val page = client.authorize(client.registerClient()).loginPage()
        fixture.clock.millis += CodeLogins.TTL_MILLIS

        // Do
        val actual = listOf(
            client.inspectConnector(owner.token, page.code), client.approveConnector(owner.token, page.code), client.loginStatus(page.id),
        ).map { it.status.value }

        // Check
        val expected = listOf(404, 404, 404)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN codes of the web version and the connector are swapped EXPECT neither fits`() = scene {
        // Prepare
        val web = webLogin()
        val page = client.authorize(client.registerClient()).loginPage()

        // Do
        val actual = listOf(
            client.inspectConnector(owner.token, web.code), client.approveConnector(owner.token, web.code), approveWeb(page.code),
        ).map { it.status.value }

        // Check
        val expected = listOf(404, 404, 404)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a web tab or nobody confirms the connector EXPECT it is refused`() = scene {
        // Prepare
        val web = webLogin()
        approveWeb(web.code)
        val tab = client.get(SyncPaths.webLoginStatus(web.id)).body<WebLoginStatusResponse>().session!!.token
        val page = client.authorize(client.registerClient()).loginPage()

        // Do
        val actual = listOf(
            client.inspectConnector(tab, page.code), client.approveConnector(tab, page.code),
            client.inspectConnector("mt_unknown", page.code), client.approveConnector("mt_unknown", page.code),
        ).map { it.status.value }

        // Check
        val expected = listOf(403, 403, 401, 401)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the approving phone is revoked before the page polls EXPECT 404`() = scene {
        // Prepare
        val member = client.joinFamily(client.createInvite(owner.token).code)
        val page = client.authorize(client.registerClient()).loginPage()
        client.approveConnector(member.token, page.code)
        client.delete(SyncPaths.device(member.deviceId)) { bearer(owner.token) }

        // Do
        val actual = client.loginStatus(page.id).status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    // Обмен кода

    @Test
    fun `WHEN the code is exchanged EXPECT bearer tokens that are never cached`() = scene {
        // Prepare
        val clientId = client.registerClient()
        val code = client.authorizationCode(clientId, owner.token)

        // Do
        val response = client.exchange(clientId, code)
        val body = response.json()
        val actual = listOf(
            response.status.value, response.headers["Cache-Control"], response.headers["Pragma"], body.keys,
            body.text("token_type"), body.text("expires_in"), body.text("scope"), accessWorks(body.text("access_token")!!),
        )

        // Check
        val expected = listOf<Any?>(
            200, "no-store", "no-cache", setOf("access_token", "token_type", "expires_in", "refresh_token", "scope"),
            "Bearer", "3600", "offline_access", true,
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a member connects Claude EXPECT an ai device of that member`() = scene {
        // Prepare
        val member = client.joinFamily(client.createInvite(owner.token).code)

        // Do
        client.connectClaude(member.token)
        val actual = aiDevices().map { it.name to it.memberId }

        // Check
        val expected = listOf("Claude" to member.memberId)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Claude Code connects on its own port EXPECT the exchange needs exactly that address`() = scene {
        // Prepare
        val clientId = client.registerClient("http://localhost/callback")
        val wrong = client.authorizationCode(clientId, owner.token, LOOPBACK)
        val right = client.authorizationCode(clientId, owner.token, LOOPBACK)

        // Do
        val actual = listOf(
            client.exchange(clientId, wrong, "redirect_uri" to "http://localhost:51235/callback"),
            client.exchange(clientId, right, "redirect_uri" to LOOPBACK),
        ).map { it.status.value }

        // Check
        val expected = listOf(400, 200)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first exchange is wrong EXPECT its error and a dead code`() = scene {
        // Prepare
        val clientId = client.registerClient()
        val stranger = client.registerClient()
        val attempts = listOf(
            arrayOf<Pair<String, String?>>("code_verifier" to VERIFIER.dropLast(1) + "A"),
            arrayOf("code_verifier" to "short"),
            arrayOf("code_verifier" to null),
            arrayOf("redirect_uri" to "https://claude.com/api/mcp/auth_callback"),
            arrayOf("redirect_uri" to null),
            arrayOf("resource" to "https://other.example.com/mcp"),
            arrayOf("client_id" to stranger),
            arrayOf("client_id" to "mcid_unknown"),
            arrayOf("client_id" to null),
        )

        // Do
        val actual = attempts.map { changes ->
            val code = client.authorizationCode(clientId, owner.token)
            val first = client.exchange(clientId, code, *changes).oauthError()
            first to client.exchange(clientId, code).oauthError()
        }

        // Check
        val dead = 400 to "invalid_grant"
        val expected = listOf(
            400 to "invalid_grant", 400 to "invalid_grant", 400 to "invalid_request", 400 to "invalid_grant", 400 to "invalid_request",
            400 to "invalid_target", 400 to "invalid_grant", 401 to "invalid_client", 401 to "invalid_client",
        ).map { it to dead }
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN every exchange failed EXPECT no ai device`() = scene {
        // Prepare
        val clientId = client.registerClient()
        val code = client.authorizationCode(clientId, owner.token)
        client.exchange(clientId, code, "code_verifier" to "short")
        client.exchange(clientId, code)

        // Do
        val actual = aiDevices().size

        // Check
        val expected = 0
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN resource is not repeated in the exchange EXPECT tokens`() = scene {
        // Prepare
        val clientId = client.registerClient()
        val code = client.authorizationCode(clientId, owner.token)

        // Do
        val actual = client.exchange(clientId, code, "resource" to null).status

        // Check
        assertEquals(HttpStatusCode.OK, actual)
    }

    @Test
    fun `WHEN the code is used again EXPECT invalid_grant and everything issued by it is dead`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)

        // Do
        val replay = client.exchange(connection.clientId, connection.code).oauthError()
        val actual = listOf(
            replay, accessWorks(connection.tokens.access), client.refresh(connection.clientId, connection.tokens.refresh).oauthError(),
            aiDevices().single().revokedAt,
        )

        // Check
        val expected = listOf<Any?>(400 to "invalid_grant", false, 400 to "invalid_grant", fixture.clock.millis)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the code is almost and exactly a minute old EXPECT only the first works`() = scene {
        // Prepare
        val clientId = client.registerClient()

        // Do
        val actual = listOf(AFTER_CODE_TTL - 1, AFTER_CODE_TTL).map { age ->
            val code = client.authorizationCode(clientId, owner.token)
            fixture.clock.millis += age
            client.exchange(clientId, code).status.value
        }

        // Check
        val expected = listOf(200, 400)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the approving phone is revoked before the exchange EXPECT invalid_grant`() = scene {
        // Prepare
        val member = client.joinFamily(client.createInvite(owner.token).code)
        val clientId = client.registerClient()
        val code = client.authorizationCode(clientId, member.token)
        client.delete(SyncPaths.device(member.deviceId)) { bearer(owner.token) }

        // Do
        val actual = client.exchange(clientId, code).oauthError()

        // Check
        val expected = 400 to "invalid_grant"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one code is exchanged in parallel EXPECT a single success`() = scene {
        // Prepare
        val clientId = client.registerClient()
        val code = client.authorizationCode(clientId, owner.token)

        // Do
        val actual = coroutineScope {
            List(6) { async(Dispatchers.IO) { client.exchange(clientId, code).status.value } }.awaitAll()
        }.sorted()

        // Check
        val expected = listOf(200) + List(5) { 400 }
        assertEquals(expected, actual)
    }

    // Обновление

    @Test
    fun `WHEN tokens are refreshed EXPECT a new working pair`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)

        // Do
        val second = client.refresh(connection.clientId, connection.tokens.refresh).tokens()
        val third = client.refresh(connection.clientId, second.refresh, resource = null).tokens()
        val actual = setOf(connection.tokens.refresh, second.refresh, third.refresh).size to accessWorks(third.access)

        // Check
        val expected = 3 to true
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a used refresh token comes after the retry window EXPECT the whole chain is dead`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        val second = client.refresh(connection.clientId, connection.tokens.refresh).tokens()
        fixture.clock.millis += OAuthStore.REFRESH_RETRY_MILLIS

        // Do
        val replay = client.refresh(connection.clientId, connection.tokens.refresh).oauthError()
        val actual = listOf(replay, accessWorks(second.access), client.refresh(connection.clientId, second.refresh).oauthError())

        // Check
        val expected = listOf<Any>(400 to "invalid_grant", false, 400 to "invalid_grant")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the refresh request is wrong EXPECT its error and the token still alive`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        val stranger = client.registerClient()

        // Do
        val errors = listOf(
            client.refresh(stranger, connection.tokens.refresh),
            client.refresh("mcid_unknown", connection.tokens.refresh),
            client.refresh(connection.clientId, connection.tokens.refresh, resource = "https://other.example.com/mcp"),
            client.refresh(connection.clientId, connection.tokens.access),
        ).map { it.oauthError() }
        val actual = errors to client.refresh(connection.clientId, connection.tokens.refresh).status.value

        // Check
        val expected =
            listOf(400 to "invalid_grant", 401 to "invalid_client", 400 to "invalid_target", 400 to "invalid_grant") to 200
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN Claude was idle for 89 and 90 days EXPECT refresh works only before the limit`() = scene {
        // Do
        val actual = listOf(DeviceAuth.AI_IDLE_MILLIS - DAY, DeviceAuth.AI_IDLE_MILLIS).map { idle ->
            val connection = client.connectClaude(owner.token)
            fixture.clock.millis += idle
            client.refresh(connection.clientId, connection.tokens.refresh).status.value
        }

        // Check
        val expected = listOf(200, 400)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN idle Claude never comes back EXPECT the family list shows it revoked only after the limit`() = scene {
        // Prepare
        client.connectClaude(owner.token)

        // Do
        fixture.clock.millis += DeviceAuth.AI_IDLE_MILLIS - 1
        val before = aiDevices().single().revokedAt
        fixture.clock.millis += 1
        val actual = before to aiDevices().single().revokedAt

        // Check
        val expected = null to fixture.clock.millis
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the refresh token outlives the idle limit EXPECT the idle device is refused and revoked`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        fixture.db.tx { c -> c.update("update oauth_token set expires_at = 'infinity'") }
        fixture.clock.millis += DeviceAuth.AI_IDLE_MILLIS

        // Do
        val error = client.refresh(connection.clientId, connection.tokens.refresh).oauthError()
        val revokedAt = fixture.db.tx { c -> c.query("select revoked_at from device where kind = 'ai'") { it.getTimestamp(1)?.time }.single() }
        val actual = error to revokedAt

        // Check
        val expected = (400 to "invalid_grant") to fixture.clock.millis
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN the device is active but its refresh token expired EXPECT invalid_grant`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        fixture.clock.millis += DeviceAuth.AI_IDLE_MILLIS
        fixture.db.tx { c -> c.update("update device set last_seen_at = ? where kind = 'ai'", ts(fixture.clock.millis)) }

        // Do
        val actual = client.refresh(connection.clientId, connection.tokens.refresh).oauthError()

        // Check
        val expected = 400 to "invalid_grant"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the connector moved to another address EXPECT old refresh tokens are refused`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        fixture.db.tx { c -> c.update("update oauth_token set resource = 'https://old.example.com/mcp'") }

        // Do
        val actual = listOf(null, CONNECTOR_URL, "https://old.example.com/mcp")
            .map { client.refresh(connection.clientId, connection.tokens.refresh, it).oauthError() }

        // Check
        val expected = List(3) { 400 to "invalid_grant" }
        assertEquals(expected, actual)
    }

    // Повтор обновления: ответ потерялся или запросов было два

    @Test
    fun `WHEN the refresh response is lost EXPECT the retry gives a working pair till the window ends`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        client.refresh(connection.clientId, connection.tokens.refresh)
        fixture.clock.millis += OAuthStore.REFRESH_RETRY_MILLIS - 1

        // Do
        val retried = client.refresh(connection.clientId, connection.tokens.refresh).tokens()
        fixture.clock.millis += DAY
        val next = client.refresh(connection.clientId, retried.refresh).tokens()
        val actual = accessWorks(next.access)

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN the token was already retried EXPECT the window still counts from the first use`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        client.refresh(connection.clientId, connection.tokens.refresh)
        fixture.clock.millis += OAuthStore.REFRESH_RETRY_MILLIS - 1
        val retried = client.refresh(connection.clientId, connection.tokens.refresh).tokens()
        fixture.clock.millis += 1

        // Do
        val late = client.refresh(connection.clientId, connection.tokens.refresh).oauthError()
        val actual = late to accessWorks(retried.access)

        // Check
        val expected = (400 to "invalid_grant") to false
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN one refresh token is used in parallel EXPECT every pair works`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)

        // Do
        val pairs = coroutineScope {
            List(6) { async(Dispatchers.IO) { client.refresh(connection.clientId, connection.tokens.refresh) } }.awaitAll()
        }.map { it.tokens() }
        val actual = pairs.map { accessWorks(it.access) } to client.refresh(connection.clientId, pairs.last().refresh).status.value

        // Check
        val expected = List(6) { true } to 200
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN both pairs of a retried refresh are used EXPECT the second use kills the device`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        val first = client.refresh(connection.clientId, connection.tokens.refresh).tokens()
        val second = client.refresh(connection.clientId, connection.tokens.refresh).tokens()

        // Do
        val winner = client.refresh(connection.clientId, second.refresh).tokens()
        val worked = accessWorks(winner.access)
        val loser = client.refresh(connection.clientId, first.refresh).oauthError()
        val actual = listOf(worked, loser, accessWorks(winner.access), client.refresh(connection.clientId, winner.refresh).oauthError())

        // Check
        val expected = listOf<Any>(true, 400 to "invalid_grant", false, 400 to "invalid_grant")
        assertEquals(expected, actual)
    }

    @Test
    @Timeout(120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `WHEN both pairs of a retried refresh are used in parallel EXPECT one success and a dead device`() =
        scene(manyAddresses = true) {
            // Do
            val actual = List(RACES) { round ->
                val connection = client.connectClaude(owner.token)
                val pairs = List(2) { client.refresh(connection.clientId, connection.tokens.refresh).tokens() }
                val (first, second) = race(round, { client.refresh(connection.clientId, pairs[0].refresh) }) {
                    client.refresh(connection.clientId, pairs[1].refresh)
                }
                val winner = listOf(first, second).single { it.status == HttpStatusCode.OK }.tokens()
                listOf(first.status.value, second.status.value).sorted() to accessWorks(winner.access)
            }.toSet()

            // Check
            val expected = setOf(listOf(200, 400) to false)
            assertEquals(expected, actual)
        }

    @Test
    fun `WHEN the token before the last one comes within the window EXPECT the whole chain is dead`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        val second = client.refresh(connection.clientId, connection.tokens.refresh).tokens()
        val third = client.refresh(connection.clientId, second.refresh).tokens()

        // Do
        val replay = client.refresh(connection.clientId, connection.tokens.refresh).oauthError()
        val actual = listOf(replay, accessWorks(third.access), client.refresh(connection.clientId, third.refresh).oauthError())

        // Check
        val expected = listOf<Any>(400 to "invalid_grant", false, 400 to "invalid_grant")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another client repeats the token within the window EXPECT a refusal and the chain alive`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        val fresh = client.refresh(connection.clientId, connection.tokens.refresh).tokens()
        val stranger = client.registerClient()

        // Do
        val actual = client.refresh(stranger, connection.tokens.refresh).oauthError() to accessWorks(fresh.access)

        // Check
        val expected = (400 to "invalid_grant") to true
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN the repeat asks for another resource EXPECT invalid_target and the new pair alive`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        val fresh = client.refresh(connection.clientId, connection.tokens.refresh).tokens()

        // Do
        val error = client.refresh(connection.clientId, connection.tokens.refresh, "https://other.example.com/mcp").oauthError()
        val actual = Triple(error, accessWorks(fresh.access), client.refresh(connection.clientId, fresh.refresh).status.value)

        // Check
        val expected = Triple(400 to "invalid_target", true, 200)
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN Claude or its phone is revoked within the window EXPECT the retry is refused`() = scene {
        // Do
        val actual = listOf<suspend (SessionResponse) -> String>(
            { member -> aiDevices().single { it.approvedBy == member.deviceId }.id },
            { member -> member.deviceId },
        ).map { target ->
            val member = client.joinFamily(client.createInvite(owner.token).code)
            val connection = client.connectClaude(member.token)
            val fresh = client.refresh(connection.clientId, connection.tokens.refresh).tokens()
            client.delete(SyncPaths.device(target(member))) { bearer(owner.token) }
            client.refresh(connection.clientId, connection.tokens.refresh).oauthError() to accessWorks(fresh.access)
        }

        // Check
        val expected = List(2) { (400 to "invalid_grant") to false }
        assertEquals<Any>(expected, actual)
    }

    // Отзыв телефона одновременно с выдачей

    /** Держит незавершённый отзыв телефона [deviceId], пока [request] не упрётся в него, и только потом фиксирует. */
    private suspend fun <T> Scene.duringRevocation(deviceId: String, lockFamilyFirst: Boolean, request: suspend () -> T): T = coroutineScope {
        fixture.db.dataSource.connection.use { c ->
            c.autoCommit = false
            val id = UUID.fromString(deviceId)
            fun revoke() = c.update("update device set revoked_at = ? where id = ?", ts(fixture.clock.millis), id)
            if (lockFamilyFirst) c.query("select 1 from family for update") { 1 } else revoke()
            val answer = async(Dispatchers.IO) { request() }
            withContext(Dispatchers.IO) {
                while (!answer.isCompleted && !isAnyoneBlocked()) delay(5)
            }
            if (lockFamilyFirst) revoke()
            c.commit()
            answer.await()
        }
    }

    private fun Scene.isAnyoneBlocked(): Boolean = fixture.db.tx { c ->
        c.query("select count(*) from pg_stat_activity where datname = current_database() and wait_event_type = 'Lock'") { it.getInt(1) }.single() > 0
    }

    @Test
    fun `WHEN the phone is being revoked while the page asks for the code EXPECT no code`() = scene {
        // Prepare
        val member = client.joinFamily(client.createInvite(owner.token).code)
        val page = client.authorize(client.registerClient()).loginPage()
        client.approveConnector(member.token, page.code)

        // Do
        val actual = duringRevocation(member.deviceId, lockFamilyFirst = false) { client.loginStatus(page.id).status }

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN the phone is being revoked during the exchange EXPECT no tokens and no deadlock`() = scene {
        // Prepare
        val member = client.joinFamily(client.createInvite(owner.token).code)
        val clientId = client.registerClient()

        // Do
        val actual = listOf(false, true).map { lockFamilyFirst ->
            fixture.db.tx { c -> c.update("update device set revoked_at = null") }
            val code = client.authorizationCode(clientId, member.token)
            duringRevocation(member.deviceId, lockFamilyFirst) { client.exchange(clientId, code).oauthError() }
        } to aiDevices().size

        // Check
        val expected = List(2) { 400 to "invalid_grant" } to 0
        assertEquals<Any>(expected, actual)
    }

    @Test
    @Timeout(120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `WHEN the phone is revoked together with the exchange EXPECT Claude is dead whatever came first`() =
        scene(manyAddresses = true) {
            // Prepare
            val clientId = client.registerClient()

            // Do
            val actual = List(RACES) { round ->
                val member = client.joinFamily(client.createInvite(owner.token).code)
                val code = client.authorizationCode(clientId, member.token)
                val (exchange, revoke) = race(round, { client.exchange(clientId, code) }) {
                    client.delete(SyncPaths.device(member.deviceId)) { bearer(owner.token) }
                }
                val issued = if (exchange.status.value == 200) exchange.tokens() else null
                listOf(
                    exchange.status.value in setOf(200, 400), revoke.status.value, issued != null && accessWorks(issued.access),
                    issued != null && client.refresh(clientId, issued.refresh).status.value != 400,
                )
            }.toSet() to aiDevices().count { it.revokedAt == null }

            // Check
            val expected = setOf(listOf<Any>(true, 204, false, false)) to 0
            assertEquals<Any>(expected, actual)
        }

    @Test
    @Timeout(120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `WHEN the phone is revoked together with the refresh EXPECT Claude is dead whatever came first`() =
        scene(manyAddresses = true) {
            // Do
            val actual = List(RACES) { round ->
                val member = client.joinFamily(client.createInvite(owner.token).code)
                val connection = client.connectClaude(member.token)
                val (refresh, revoke) = race(round, { client.refresh(connection.clientId, connection.tokens.refresh) }) {
                    client.delete(SyncPaths.device(member.deviceId)) { bearer(owner.token) }
                }
                val issued = if (refresh.status.value == 200) refresh.tokens() else null
                listOf(
                    refresh.status.value in setOf(200, 400), revoke.status.value,
                    accessWorks(connection.tokens.access) || issued != null && accessWorks(issued.access),
                    issued != null && client.refresh(connection.clientId, issued.refresh).status.value != 400,
                )
            }.toSet() to aiDevices().count { it.revokedAt == null }

            // Check
            val expected = setOf(listOf<Any>(true, 204, false, false)) to 0
            assertEquals<Any>(expected, actual)
        }

    /** Оба запроса сразу; сдвиг старта меняется с [round], чтобы пройти разные порядки. */
    private suspend fun race(
        round: Int,
        claude: suspend () -> HttpResponse,
        phone: suspend () -> HttpResponse,
    ): Pair<HttpResponse, HttpResponse> = coroutineScope {
        val shift = round % 9 - 4
        val first = async(Dispatchers.IO) { delay(maxOf(0, shift).toLong()); claude() }
        val second = async(Dispatchers.IO) { delay(maxOf(0, -shift).toLong()); phone() }
        first.await() to second.await()
    }

    // Отзыв телефона вместе с подключённым им Claude

    @Test
    fun `WHEN the owner revokes a phone or its member leaves EXPECT its Claude dies at once`() = scene {
        // Do
        val actual = listOf<(SessionResponse) -> String>({ owner.token }, { it.token }).map { revoker ->
            val member = client.joinFamily(client.createInvite(owner.token).code)
            val connection = client.connectClaude(member.token)
            client.delete(SyncPaths.device(member.deviceId)) { bearer(revoker(member)) }
            listOf(
                accessWorks(connection.tokens.access), client.refresh(connection.clientId, connection.tokens.refresh).oauthError(),
                aiDevices().single { it.approvedBy == member.deviceId }.revokedAt,
            )
        }

        // Check
        val expected = List(2) { listOf<Any?>(false, 400 to "invalid_grant", fixture.clock.millis) }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one phone of the member is revoked EXPECT Claude of the other phone and the web tab stay`() = scene {
        // Prepare
        val recovery = client.post(SyncPaths.ownerInvites(owner.familyId)) {
            header(SyncHeaders.BOOTSTRAP_SECRET, fixture.bootstrapSecret)
        }.body<CreateInviteResponse>()
        val second = client.joinFamily(recovery.code)
        val firstClaude = client.connectClaude(owner.token)
        val secondClaude = client.connectClaude(second.token)
        val web = webLogin()
        approveWeb(web.code)
        val tab = client.get(SyncPaths.webLoginStatus(web.id)).body<WebLoginStatusResponse>().session!!.token

        // Do
        client.delete(SyncPaths.device(owner.deviceId)) { bearer(second.token) }
        val actual = listOf(
            accessWorks(firstClaude.tokens.access), accessWorks(secondClaude.tokens.access),
            client.get(SyncPaths.FAMILY) { bearer(tab) }.status == HttpStatusCode.OK,
        )

        // Check
        val expected = listOf(false, true, true)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN revoking the phone is refused EXPECT its Claude still works`() = scene {
        // Prepare
        val member = client.joinFamily(client.createInvite(owner.token).code)
        val connection = client.connectClaude(owner.token)

        // Do
        val statuses = listOf(owner.token, member.token)
            .map { token -> client.delete(SyncPaths.device(owner.deviceId)) { bearer(token) }.status.value }
        val actual = statuses to accessWorks(connection.tokens.access)

        // Check
        val expected = listOf(409, 403) to true
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family is listed EXPECT only Claude names the phone that approved it`() = scene {
        // Prepare
        client.connectClaude(owner.token)

        // Do
        val actual = family().devices.map { it.kind to it.approvedBy }.toSet()

        // Check
        val expected = setOf(DeviceKinds.APP to null, DeviceKinds.AI to owner.deviceId)
        assertEquals(expected, actual)
    }

    // Отзыв и чужие пути

    @Test
    fun `WHEN the phone revokes Claude EXPECT both tokens die at once`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        client.delete(SyncPaths.device(aiDevices().single().id)) { bearer(owner.token) }

        // Do
        val actual = accessWorks(connection.tokens.access) to client.refresh(connection.clientId, connection.tokens.refresh).oauthError()

        // Check
        val expected = false to (400 to "invalid_grant")
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN Claude revokes any token of its own EXPECT the device is revoked`() = scene {
        // Do
        val actual = listOf<(Tokens) -> String>({ it.access }, { it.refresh }).map { pick ->
            val connection = client.connectClaude(owner.token)
            val status = client.form("/oauth/revoke", "client_id" to connection.clientId, "token" to pick(connection.tokens)).status.value
            status to accessWorks(connection.tokens.access)
        }

        // Check
        val expected = listOf(200 to false, 200 to false)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a stranger revokes the token EXPECT 200 and nothing happens`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        val stranger = client.registerClient()

        // Do
        val statuses = listOf(
            client.form("/oauth/revoke", "client_id" to stranger, "token" to connection.tokens.access),
            client.form("/oauth/revoke", "token" to connection.tokens.access),
            client.form("/oauth/revoke", "client_id" to connection.clientId, "token" to "unknown"),
        ).map { it.status.value }
        val actual = statuses to accessWorks(connection.tokens.access)

        // Check
        val expected = listOf(200, 200, 200) to true
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Claude tokens are used on the sync api EXPECT 401 everywhere`() = scene {
        // Prepare
        val tokens = client.connectClaude(owner.token).tokens
        val page = client.authorize(client.registerClient()).loginPage()

        // Do
        val actual = listOf(tokens.access, tokens.refresh).flatMap { token ->
            listOf(
                client.get(SyncPaths.FAMILY) { bearer(token) },
                client.get(SyncPaths.PULL) { bearer(token) },
                client.post(SyncPaths.INVITES) { bearer(token) },
                client.delete(SyncPaths.device(owner.deviceId)) { bearer(token) },
                client.approveConnector(token, page.code),
            ).map { it.status.value }
        }

        // Check
        val expected = List(10) { 401 }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the owner has one phone and Claude EXPECT the phone cannot be revoked`() = scene {
        // Prepare
        client.connectClaude(owner.token)

        // Do
        val actual = client.delete(SyncPaths.device(owner.deviceId)) { bearer(owner.token) }.status

        // Check
        assertEquals(HttpStatusCode.Conflict, actual)
    }

    // Форма запроса токена

    @Test
    fun `WHEN the token request has a wrong form EXPECT an oauth error`() = scene {
        // Prepare
        val clientId = client.registerClient()
        val form = ContentType.Application.FormUrlEncoded
        suspend fun send(type: ContentType, body: String) =
            client.post("/oauth/token") { setBody(io.ktor.http.content.TextContent(body, type)) }.oauthError()

        // Do
        val actual = listOf(
            send(ContentType.Application.Json, """{"grant_type":"refresh_token"}"""),
            send(form, "client_id=$clientId"),
            send(form, "client_id=$clientId&grant_type=password"),
            send(form, "client_id=$clientId&grant_type=authorization_code"),
            send(form, "client_id=$clientId&grant_type=refresh_token"),
            send(form, "client_id=$clientId&grant_type=refresh_token&refresh_token=a&refresh_token=b"),
            send(form, "client_id=$clientId&grant_type=refresh_token&refresh_token=%zz"),
        )

        // Check
        val expected = listOf(
            415 to "invalid_request", 400 to "invalid_request", 400 to "unsupported_grant_type", 400 to "invalid_request",
            400 to "invalid_request", 400 to "invalid_request", 400 to "invalid_request",
        )
        assertEquals<Any>(expected, actual)
    }

    // Лимиты

    @Test
    fun `WHEN each group of paths is flooded EXPECT its own limit`() = scene {
        // Do
        val page = List(OAUTH_LOGIN_LIMIT - 2) { client.authorize("any").status.value } +
            client.inspectConnector(owner.token, "AAAAAA").status.value + client.approveConnector(owner.token, "AAAAAA").status.value +
            client.inspectConnector(owner.token, "AAAAAA").status.value
        val status = List(OAUTH_STATUS_LIMIT + 1) { client.loginStatus("any").status.value }
        val registrations = List(OAUTH_REGISTER_LIMIT + 1) { client.registerRaw("{}").status.value }
        val tokenRequests = List(OAUTH_TOKEN_LIMIT) { client.form("/oauth/token").status.value } + client.form("/oauth/revoke").status.value
        val actual = listOf(page, status, registrations, tokenRequests).map { statuses -> statuses.indexOf(429) }

        // Check
        val expected = listOf(OAUTH_LOGIN_LIMIT, OAUTH_STATUS_LIMIT, OAUTH_REGISTER_LIMIT, OAUTH_TOKEN_LIMIT)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one IPv6 network changes addresses EXPECT a common limit that spares its neighbour`() = scene {
        // Prepare
        suspend fun open(address: String) =
            client.get("/oauth/authorize?client_id=any") { header(HttpHeaders.XForwardedFor, address) }.status.value

        // Do
        val statuses = List(OAUTH_LOGIN_LIMIT + 1) { open("2001:db8:1:1::${it + 1}") }
        val actual = statuses.indexOf(429) to open("2001:db8:1:2::1")

        // Check
        val expected = OAUTH_LOGIN_LIMIT to 400
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN five people behind one address connect at once EXPECT everyone gets in with the production limits`() {
        val limits = ServerConfig(dbUrl = "", dbUser = "", dbPassword = "")
        scene(rateLimitPerMinute = limits.authRateLimitPerMinute) {
            // Prepare
            val people = listOf(owner) + List(4) { client.joinFamily(client.createInvite(owner.token).code, "Member $it") }

            // Do: каждый ждёт на странице минуту — тридцать опросов
            val actual = coroutineScope {
                people.map { person ->
                    async(Dispatchers.IO) {
                        val clientId = client.registerClient()
                        val page = client.authorize(clientId).loginPage()
                        val waiting = List(30) { client.loginStatus(page.id).json().text("status") }.toSet()
                        client.inspectConnector(person.token, page.code)
                        client.approveConnector(person.token, page.code)
                        val code = Url(client.loginStatus(page.id).json().text("redirect")!!).parameters["code"]!!
                        val tokens = client.exchange(clientId, code).tokens()
                        waiting to accessWorks(client.refresh(clientId, tokens.refresh).tokens().access)
                    }
                }.awaitAll()
            }

            // Check
            val expected = List(5) { setOf<String?>("pending") to true }
            assertEquals(expected, actual)
        }
    }

    // Размер и сжатие тела

    @Test
    fun `WHEN the body is over 64 KB EXPECT 413 on every connector path`() = scene {
        // Prepare
        val json = """{"id":"${"a".repeat(OAUTH_BODY_LIMIT_BYTES.toInt())}"}"""
        val form = "token=" + "a".repeat(OAUTH_BODY_LIMIT_BYTES.toInt())
        suspend fun send(path: String, body: String, type: ContentType) = client.post(path) {
            bearer(owner.token)
            setBody(TextContent(body, type))
        }.status.value

        // Do
        val actual = listOf(
            send("/oauth/authorize/status", json, ContentType.Application.Json),
            send("/oauth/register", json, ContentType.Application.Json),
            send("/%6Fauth//register", json, ContentType.Application.Json),
            send(SyncPaths.CONNECTOR_LOGIN_INSPECT, json, ContentType.Application.Json),
            send(SyncPaths.CONNECTOR_LOGIN_APPROVE, json, ContentType.Application.Json),
            send("/oauth/token", form, ContentType.Application.FormUrlEncoded),
            send("/oauth/revoke", form, ContentType.Application.FormUrlEncoded),
        )

        // Check
        val expected = List(7) { 413 }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the length of a big body is not declared EXPECT 413 as well`() = scene {
        // Prepare
        val body = object : OutgoingContent.WriteChannelContent() {
            override val contentType = ContentType.Application.Json
            override suspend fun writeTo(channel: ByteWriteChannel) =
                channel.writeStringUtf8("""{"id":"${"a".repeat(OAUTH_BODY_LIMIT_BYTES.toInt())}"}""")
        }

        // Do
        val actual = client.post("/oauth/authorize/status") { setBody(body) }.status

        // Check
        assertEquals(HttpStatusCode.PayloadTooLarge, actual)
    }

    @Test
    fun `WHEN the body is compressed EXPECT 415 on connector paths only`() = scene {
        // Prepare
        val gzip = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write("""{"id":"any"}""".toByteArray()) } }.toByteArray()
        suspend fun send(path: String, encoding: String, body: ByteArray) = client.post(path) {
            header(HttpHeaders.ContentEncoding, encoding)
            setBody(ByteArrayContent(body, ContentType.Application.Json))
        }.status.value

        // Do
        val actual = listOf(
            send("/oauth/authorize/status", "gzip", gzip),
            send("/%6fauth/authorize/status", "gzip", gzip),
            send("/oauth/token", "identity, gzip", gzip),
            send("/v1/connector/login/approve", "br", gzip),
            send("/oauth/authorize/status", "identity", """{"id":"any"}""".toByteArray()),
            send(SyncPaths.JOIN, "gzip", gzip),
        )

        // Check
        val expected = listOf(415, 415, 415, 415, 404, 400)
        assertEquals(expected, actual)
    }

    // Хранение и логи

    @Test
    fun `WHEN Claude is connected EXPECT no raw secret in the database`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        val secrets = listOf(connection.code, connection.tokens.access, connection.tokens.refresh)

        // Do
        val rows = fixture.db.tx { c ->
            listOf("oauth_client", "oauth_code", "oauth_token", "device").flatMap { table ->
                c.query("select t::text from $table t") { it.getString(1) }
            }
        }
        val hex = secrets.map { secret -> secret.toByteArray().joinToString("") { "%02x".format(it) } }
        val actual = (secrets + hex).filter { secret -> rows.any { secret in it } }

        // Check
        val expected = emptyList<String>()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Claude connects and refreshes EXPECT no secret in the log`() = scene {
        // Prepare
        val root = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        root.addAppender(appender)

        // Do
        val clientId = client.registerClient()
        val page = client.authorize(clientId, "state" to "secret-state").loginPage()
        client.approveConnector(owner.token, page.code)
        val code = Url(client.loginStatus(page.id).json().text("redirect")!!).parameters["code"]!!
        val tokens = client.exchange(clientId, code).tokens()
        client.refresh(clientId, tokens.refresh)
        root.detachAppender(appender)
        val lines = appender.list.toList().map { it.formattedMessage + it.throwableProxy?.message.orEmpty() }
        val leaked = listOf(page.id, page.code, "secret-state", code, tokens.access, tokens.refresh, VERIFIER)
            .filter { secret -> lines.any { secret in it } }
        val actual = lines.any { "/oauth/token" in it } to leaked

        // Check
        val expected = true to emptyList<String>()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a refresh token is repeated and then reused EXPECT one line for each without secrets`() = scene {
        // Prepare
        val logger = LoggerFactory.getLogger(OAuthStore::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        val connection = client.connectClaude(owner.token)
        client.refresh(connection.clientId, connection.tokens.refresh)
        logger.addAppender(appender)

        // Do
        client.refresh(connection.clientId, connection.tokens.refresh)
        fixture.clock.millis += OAuthStore.REFRESH_RETRY_MILLIS
        repeat(2) { client.refresh(connection.clientId, connection.tokens.refresh) }
        logger.detachAppender(appender)
        val actual = appender.list.map { it.formattedMessage }

        // Check
        val expected = listOf("OAuth refresh token repeated within the retry window", "OAuth refresh token reused, access revoked")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the request is refused or the database fails EXPECT no secret in the log`() = scene {
        // Prepare
        val root = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        val connection = client.connectClaude(owner.token)
        val code = client.authorizationCode(connection.clientId, owner.token)
        root.addAppender(appender)

        // Do
        client.authorize(connection.clientId, "state" to "secret-state", "resource" to null)
        fixture.db.tx { c -> c.update("alter table oauth_token rename to oauth_token_gone") }
        val statuses = listOf(
            client.exchange(connection.clientId, code), client.refresh(connection.clientId, connection.tokens.refresh),
            client.form("/oauth/revoke", "client_id" to connection.clientId, "token" to connection.tokens.access),
        ).map { it.status.value }
        root.detachAppender(appender)
        val lines = appender.list.toList().map { event ->
            event.formattedMessage + generateSequence(event.throwableProxy) { it.cause }.joinToString { it.message.orEmpty() }
        }
        val secrets = listOf("secret-state", code, connection.tokens.access, connection.tokens.refresh, VERIFIER)
        val actual = Triple(statuses, lines.count { it.startsWith("Unhandled error") }, secrets.filter { secret -> lines.any { secret in it } })

        // Check
        val expected = Triple(listOf(500, 500, 500), 3, emptyList<String>())
        assertEquals(expected, actual)
    }

    /** Настоящий Netty и голый сокет: тестовый клиент сам не отправит битые проценты. */
    @Test
    fun `WHEN the query cannot be decoded EXPECT 400 and nothing in the log`() {
        // Prepare
        val fixture = ServerFixture(connectorUrl = CONNECTOR_URL)
        val root = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        val server = embeddedServer(Netty, port = 0, host = "127.0.0.1") { module(fixture.deps) }.start(wait = false)
        val port = runBlocking { server.engine.resolvedConnectors().first().port }
        root.addAppender(appender)

        // Do
        val response = try {
            Socket("127.0.0.1", port).use { socket ->
                socket.getOutputStream().write(
                    "GET /oauth/authorize?client_id=x&state=secret-state%zz HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n".toByteArray(),
                )
                socket.getInputStream().readBytes().decodeToString()
            }
        } finally {
            server.stop(0, 1_000)
            root.detachAppender(appender)
        }
        val leaked = appender.list.toList().any { "secret-state" in it.formattedMessage + it.throwableProxy?.message.orEmpty() }
        val actual = Triple(response.lineSequence().first().trim(), response.lines().single { "{" in it }, leaked)

        // Check
        val expected = Triple("HTTP/1.1 400 Bad Request", """{"error":"bad_request"}""", false)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tokens are issued EXPECT unused refresh tokens stay till they expire`() = scene {
        // Prepare
        client.connectClaude(owner.token)
        fun refreshTokens() = fixture.db.tx { c -> c.query("select count(*) from oauth_token where kind = 'refresh'") { it.getInt(1) }.single() }

        // Do
        fixture.clock.millis += DeviceAuth.AI_IDLE_MILLIS - 1
        client.connectClaude(owner.token)
        val before = refreshTokens()
        fixture.clock.millis += 1
        client.connectClaude(owner.token)
        val actual = before to refreshTokens()

        // Check
        val expected = 2 to 2
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tokens are issued EXPECT old codes and dead tokens are cleaned`() = scene {
        // Prepare
        val connection = client.connectClaude(owner.token)
        val second = client.refresh(connection.clientId, connection.tokens.refresh).tokens()
        fixture.clock.millis += 2 * DAY

        // Do
        client.refresh(connection.clientId, second.refresh)
        val actual = fixture.db.tx { c ->
            c.query(
                """select (select count(*) from oauth_code), (select count(*) from oauth_token where kind = 'access'),
                   (select count(*) from oauth_token where kind = 'refresh')""",
            ) { listOf(it.getInt(1), it.getInt(2), it.getInt(3)) }.single()
        }

        // Check
        val expected = listOf(0, 1, 3)
        assertEquals(expected, actual)
    }
}
