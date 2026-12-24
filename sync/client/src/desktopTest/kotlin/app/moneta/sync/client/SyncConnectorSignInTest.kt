package app.moneta.sync.client

import app.moneta.core.model.common.ConnectorSignInCheck
import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.WebSignInCheck
import app.moneta.sync.protocol.api.DeviceKinds
import app.moneta.sync.protocol.api.SyncJson
import app.moneta.sync.protocol.api.WebLoginStartRequest
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.parameters
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.MessageDigest
import java.util.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val RESOURCE = "https://sync.example.com/mcp"
private const val CALLBACK = "https://claude.ai/api/mcp/auth_callback"
private const val GEMINI_CALLBACK = "https://oauth-redirect.googleusercontent.com/r/user_bound_custom-mcp-1-sync_example_com"
private const val VERIFIER = "moneta-test-verifier-0123456789-0123456789-abc"
private val CHALLENGE = Base64.getUrlEncoder().withoutPadding()
    .encodeToString(MessageDigest.getInstance("SHA-256").digest(VERIFIER.toByteArray()))
private val PAGE_REQUEST = Regex("""data-id="([^"]+)" data-code="([^"]+)"""")

/** «Подключить Claude или Gemini» on the phone against a real server; Claude's side is plain HTTP. */
class SyncConnectorSignInTest {
    private val server = TestServer(connectorUrl = RESOURCE)
    private val phone = TestClient("phone", System.currentTimeMillis())
    private val claude = HttpClient(OkHttp)
    private val connectorSignIn = SyncConnectorSignIn(phone.engine, phone.api, phone.tokens)

    @AfterTest
    fun tearDown() {
        claude.close()
        phone.close()
        server.close()
    }

    private fun field(json: String, name: String): String =
        SyncJson.parseToJsonElement(json).jsonObject.getValue(name).jsonPrimitive.content

    private suspend fun register(callback: String = CALLBACK): String = field(
        claude.post(server.url + "/oauth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"redirect_uris":["$callback"]}""")
        }.bodyAsText(),
        "client_id",
    )

    /** The id of the request and the code the page shows. */
    private suspend fun openPage(clientId: String, callback: String = CALLBACK): Pair<String, String> {
        val page = claude.get(server.url + "/oauth/authorize") {
            parameter("response_type", "code")
            parameter("client_id", clientId)
            parameter("redirect_uri", callback)
            parameter("code_challenge", CHALLENGE)
            parameter("code_challenge_method", "S256")
            parameter("resource", RESOURCE)
            parameter("state", "s1")
        }.bodyAsText()
        val (id, code) = PAGE_REQUEST.find(page)!!.destructured
        return id to code
    }

    private suspend fun pollRedirect(requestId: String): Url = Url(
        field(
            claude.post(server.url + "/oauth/authorize/status") {
                contentType(ContentType.Application.Json)
                setBody("""{"id":"$requestId"}""")
            }.bodyAsText(),
            "redirect",
        ),
    )

    private suspend fun exchange(clientId: String, code: String): String = claude.submitForm(
        server.url + "/oauth/token",
        parameters {
            append("grant_type", "authorization_code")
            append("client_id", clientId)
            append("code", code)
            append("redirect_uri", CALLBACK)
            append("code_verifier", VERIFIER)
            append("resource", RESOURCE)
        },
    ).bodyAsText()

    @Test
    fun `WHEN the phone inspects the page code EXPECT Claude and where the access goes`() = runBlocking {
        // Prepare
        phone.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")
        val (_, code) = openPage(register())

        // Do
        val actual = connectorSignIn.inspect(code)

        // Check
        val expected = ConnectorSignInCheck.Found("Claude", "claude.ai", "Claude", "Anthropic")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the page waits for Gemini EXPECT Gemini with Google as the recipient and the approval accepted`() = runBlocking {
        // Prepare
        phone.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")
        val (_, code) = openPage(register(GEMINI_CALLBACK), GEMINI_CALLBACK)

        // Do
        val actual = connectorSignIn.inspect(code) to connectorSignIn.approve(code)

        // Check
        val expected = ConnectorSignInCheck.Found("Gemini", "oauth-redirect.googleusercontent.com", "Gemini", "Google") to SignInResult.Approved
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the phone approves and Claude takes the tokens EXPECT a Claude device in the family`() = runBlocking {
        // Prepare
        phone.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")
        val clientId = register()
        val (requestId, code) = openPage(clientId)
        connectorSignIn.approve(code)
        exchange(clientId, pollRedirect(requestId).parameters["code"]!!)

        // Do
        phone.engine.sync()
        val actual = phone.engine.family.value!!.devices.filter { it.kind == DeviceKinds.AI }.map { it.name to it.revokedAt }

        // Check
        val expected = listOf("Claude" to null)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the phone revokes the Claude device EXPECT the refresh token refused`() = runBlocking {
        // Prepare
        phone.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")
        val clientId = register()
        val (requestId, code) = openPage(clientId)
        connectorSignIn.approve(code)
        val tokens = exchange(clientId, pollRedirect(requestId).parameters["code"]!!)
        val refreshToken = field(tokens, "refresh_token")
        phone.engine.sync()
        phone.engine.revokeDevice(phone.engine.family.value!!.devices.single { it.kind == DeviceKinds.AI }.id)

        // Do
        val response = claude.submitForm(
            server.url + "/oauth/token",
            parameters {
                append("grant_type", "refresh_token")
                append("client_id", clientId)
                append("refresh_token", refreshToken)
            },
        ).bodyAsText()
        val actual = field(response, "error")

        // Check
        assertEquals("invalid_grant", actual)
    }

    @Test
    fun `WHEN the code is from the web sign-in EXPECT the connector does not find it`() = runBlocking {
        // Prepare
        phone.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")
        val code = phone.api.startWebLogin(server.url, WebLoginStartRequest("Firefox · Windows")).code
        val expected = ConnectorSignInCheck.Failed(SignInResult.NotFound) to SignInResult.NotFound

        // Do
        val actual = connectorSignIn.inspect(code) to connectorSignIn.approve(code)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the code is from the connector page EXPECT the web sign-in does not find it`() = runBlocking {
        // Prepare
        phone.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")
        val (_, code) = openPage(register())
        val webSignIn = SyncWebSignIn(phone.engine)
        val expected = WebSignInCheck.Failed(SignInResult.NotFound) to SignInResult.NotFound

        // Do
        val actual = webSignIn.inspect(code) to webSignIn.approve(code)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the phone is not in a family EXPECT not in family without asking the server`() = runBlocking {
        // Prepare
        server.close()
        val expected = ConnectorSignInCheck.Failed(SignInResult.NotInFamily) to SignInResult.NotInFamily

        // Do
        val actual = connectorSignIn.inspect("ABCDEF") to connectorSignIn.approve("ABCDEF")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server has the connector off EXPECT not found`() = runBlocking {
        // Prepare
        TestServer().use { plain ->
            phone.engine.createFamily(plain.url, plain.secret, "Family", "Мама", "Pixel")
            val expected = ConnectorSignInCheck.Failed(SignInResult.NotFound) to SignInResult.NotFound

            // Do
            val actual = connectorSignIn.inspect("ABCDEF") to connectorSignIn.approve("ABCDEF")

            // Check
            assertEquals(expected, actual)
        }
    }
}
