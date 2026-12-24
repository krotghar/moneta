package app.moneta.server

import app.moneta.server.oauth.OAuthStore
import app.moneta.sync.protocol.api.ConnectorLoginCodeRequest
import app.moneta.sync.protocol.api.SyncJson
import app.moneta.sync.protocol.api.SyncPaths
import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.parameters
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal const val CONNECTOR_URL = "https://sync.example.com/mcp"
internal const val ISSUER = "https://sync.example.com"
internal const val CLAUDE_CALLBACK = "https://claude.ai/api/mcp/auth_callback"

// Пара из RFC 7636, приложение B.
internal const val VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
internal const val CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"

/** Клиент, который не ходит по редиректам: их адрес и проверяется. */
internal fun ApplicationTestBuilder.oauthClient(): HttpClient = createClient {
    followRedirects = false
    install(ContentNegotiation) { json(SyncJson) }
}

internal suspend fun HttpResponse.json(): JsonObject = Json.parseToJsonElement(bodyAsText()).jsonObject
internal fun JsonObject.text(name: String): String? = this[name]?.jsonPrimitive?.content
internal suspend fun HttpResponse.oauthError(): Pair<Int, String?> = status.value to json().text("error")

internal suspend fun HttpClient.registerRaw(body: String): HttpResponse = post("/oauth/register") {
    contentType(ContentType.Application.Json)
    setBody(io.ktor.http.content.TextContent(body, ContentType.Application.Json))
}

internal suspend fun HttpClient.registerClient(redirectUri: String = CLAUDE_CALLBACK): String =
    registerRaw("""{"client_name":"X","redirect_uris":["$redirectUri"]}""").json().text("client_id")!!

/** Верные параметры `/oauth/authorize`; `null` в [changes] убирает параметр. */
internal suspend fun HttpClient.authorize(clientId: String, vararg changes: Pair<String, String?>): HttpResponse {
    val valid = mapOf(
        "response_type" to "code",
        "client_id" to clientId,
        "redirect_uri" to CLAUDE_CALLBACK,
        "code_challenge" to CHALLENGE,
        "code_challenge_method" to "S256",
        "resource" to CONNECTOR_URL,
        "state" to "st&ate 1",
        "scope" to "offline_access unknown",
    )
    return get("/oauth/authorize") { (valid + changes).forEach { (name, value) -> if (value != null) parameter(name, value) } }
}

internal class LoginPage(val id: String, val code: String)

internal suspend fun HttpResponse.loginPage(): LoginPage {
    val html = bodyAsText()
    fun data(name: String) = Regex("data-$name=\"([^\"]+)\"").find(html)!!.groupValues[1]
    return LoginPage(data("id"), data("code"))
}

internal suspend fun HttpClient.inspectConnector(token: String, code: String): HttpResponse = post(SyncPaths.CONNECTOR_LOGIN_INSPECT) {
    bearer(token)
    contentType(ContentType.Application.Json)
    setBody(ConnectorLoginCodeRequest(code))
}

internal suspend fun HttpClient.approveConnector(token: String, code: String): HttpResponse = post(SyncPaths.CONNECTOR_LOGIN_APPROVE) {
    bearer(token)
    contentType(ContentType.Application.Json)
    setBody(ConnectorLoginCodeRequest(code))
}

internal suspend fun HttpClient.loginStatus(id: String): HttpResponse = post("/oauth/authorize/status") {
    contentType(ContentType.Application.Json)
    setBody(mapOf("id" to id))
}

/** Код авторизации: страница открыта, телефон [approverToken] разрешил, страница забрала адрес возврата. */
internal suspend fun HttpClient.authorizationCode(
    clientId: String,
    approverToken: String,
    redirectUri: String = CLAUDE_CALLBACK,
): String {
    val page = authorize(clientId, "redirect_uri" to redirectUri).loginPage()
    approveConnector(approverToken, page.code)
    return Url(loginStatus(page.id).json().text("redirect")!!).parameters["code"]!!
}

internal suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String?>): HttpResponse =
    submitForm(path, parameters { fields.forEach { (name, value) -> if (value != null) append(name, value) } })

internal suspend fun HttpClient.exchange(clientId: String, code: String, vararg changes: Pair<String, String?>): HttpResponse {
    val valid = mapOf(
        "grant_type" to "authorization_code",
        "client_id" to clientId,
        "code" to code,
        "redirect_uri" to CLAUDE_CALLBACK,
        "code_verifier" to VERIFIER,
        "resource" to CONNECTOR_URL,
    )
    return form("/oauth/token", *(valid + changes).toList().toTypedArray())
}

internal suspend fun HttpClient.refresh(clientId: String, token: String, resource: String? = CONNECTOR_URL): HttpResponse =
    form("/oauth/token", "grant_type" to "refresh_token", "client_id" to clientId, "refresh_token" to token, "resource" to resource)

internal class Tokens(val access: String, val refresh: String)

internal suspend fun HttpResponse.tokens(): Tokens = json().let { Tokens(it.text("access_token")!!, it.text("refresh_token")!!) }

/** Подключённый Claude: [clientId], код, по которому он вошёл, и его токены. */
internal class Connection(val clientId: String, val code: String, val tokens: Tokens)

internal suspend fun HttpClient.connectClaude(approverToken: String): Connection {
    val clientId = registerClient()
    val code = authorizationCode(clientId, approverToken)
    return Connection(clientId, code, exchange(clientId, code).tokens())
}

/** Access-токен Gemini, подключённого телефоном [approverToken]; [redirectUri] — приложения или CLI. */
internal suspend fun HttpClient.connectGemini(approverToken: String, redirectUri: String): String {
    val registered = registerRaw("""{"redirect_uris":["$redirectUri"],"token_endpoint_auth_method":"client_secret_post"}""").json()
    val clientId = registered.text("client_id")!!
    val page = authorize(clientId, "redirect_uri" to redirectUri).loginPage()
    post(SyncPaths.CONNECTOR_LOGIN_APPROVE) {
        bearer(approverToken)
        contentType(ContentType.Application.Json)
        setBody(ConnectorLoginCodeRequest(page.code, namesAssistant = true))
    }
    val code = Url(loginStatus(page.id).json().text("redirect")!!).parameters["code"]!!
    return exchange(clientId, code, "redirect_uri" to redirectUri, "client_secret" to registered.text("client_secret")).tokens().access
}

internal const val AFTER_CODE_TTL = OAuthStore.CODE_TTL_MILLIS
internal val LOCATION = HttpHeaders.Location
