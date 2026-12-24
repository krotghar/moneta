package app.moneta.server.oauth

import app.moneta.server.ApiException
import app.moneta.server.CONNECTOR_PATH
import app.moneta.server.auth.CodeLogins
import app.moneta.server.auth.DeviceAuth
import app.moneta.server.clientNetwork
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.ConnectorLoginCodeRequest
import app.moneta.sync.protocol.api.ConnectorLoginInspectResponse
import app.moneta.sync.protocol.api.SyncPaths
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.URLDecodeException
import io.ktor.http.decodeURLPart
import io.ktor.http.encodeURLParameter
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.contentType
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.request.receiveParameters
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

val OAUTH_REGISTER_RATE_LIMIT = RateLimitName("oauth-register")
val OAUTH_LOGIN_RATE_LIMIT = RateLimitName("oauth-login")
val OAUTH_STATUS_RATE_LIMIT = RateLimitName("oauth-status")
val OAUTH_TOKEN_RATE_LIMIT = RateLimitName("oauth-token")

/** Лимиты — в минуту с одной сети. Регистрация и токены: Claude ходит за всех своих пользователей с общих адресов. */
const val OAUTH_REGISTER_LIMIT = 30
const val OAUTH_TOKEN_LIMIT = 120

/** Подключение тратит три запроса (страница, просмотр кода, подтверждение), за одним адресом — вся семья. */
const val OAUTH_LOGIN_LIMIT = 30

/** Открытая страница делает 30 запросов в минуту. */
const val OAUTH_STATUS_LIMIT = 600

/** Предел тела на путях входа из Claude: они открыты всем. */
const val OAUTH_BODY_LIMIT_BYTES = 64L * 1024

private const val MAX_REDIRECT_URIS = 10
private const val MAX_STATE_LENGTH = 2_000
private const val SCOPE = "offline_access"
private const val GRANT_CODE = "authorization_code"
private const val GRANT_REFRESH = "refresh_token"
private val CLIENT_ID = Regex("[A-Za-z0-9_-]{1,100}")
private val CODE_CHALLENGE = Regex("[A-Za-z0-9_-]{43}")

/** `id` — в теле, а не в пути: путь попадает в лог. */
@Serializable
private class AuthorizeStatusRequest(val id: String)

@Serializable
private class AuthorizeStatusResponse(val status: String, val redirect: String? = null)

/**
 * Вход из Claude (OAuth 2.1, спецификация авторизации MCP): Claude регистрируется и открывает страницу с кодом, телефон
 * семьи вводит код и разрешает доступ, страница возвращает Claude код авторизации, а тот меняет его на токены
 * устройства `ai` подтвердившего участника.
 */
internal fun Route.oauthRoutes(auth: DeviceAuth, addresses: OAuthAddresses, store: OAuthStore, logins: CodeLogins<Authorization>) {
    metadataRoutes(addresses)

    rateLimit(OAUTH_REGISTER_RATE_LIMIT) {
        post(OAuthPaths.REGISTER) { call.register(store) }
    }

    rateLimit(OAUTH_LOGIN_RATE_LIMIT) {
        get(OAuthPaths.AUTHORIZE) { call.authorize(addresses, store, logins) }

        post(SyncPaths.CONNECTOR_LOGIN_INSPECT) {
            auth.authenticateApp(call)
            val pending = logins.inspect(call.receive<ConnectorLoginCodeRequest>().code) ?: notFound()
            val redirect = pending.payload.redirect
            call.respond(ConnectorLoginInspectResponse(redirect.clientName, redirect.host, pending.expiresAt))
        }

        post(SyncPaths.CONNECTOR_LOGIN_APPROVE) {
            val principal = auth.authenticateApp(call)
            if (!logins.approve(call.receive<ConnectorLoginCodeRequest>().code, principal.deviceId)) notFound()
            call.respond(HttpStatusCode.NoContent)
        }
    }

    rateLimit(OAUTH_STATUS_RATE_LIMIT) {
        post(OAuthPaths.AUTHORIZE_STATUS) {
            call.noStore()
            val response = when (val poll = logins.poll(call.receive<AuthorizeStatusRequest>().id)) {
                CodeLogins.Poll.Waiting -> AuthorizeStatusResponse("pending")
                CodeLogins.Poll.Unknown -> notFound()
                is CodeLogins.Poll.Approved -> {
                    val code = store.createCode(poll.payload, poll.approverDeviceId) ?: notFound()
                    AuthorizeStatusResponse("approved", poll.payload.redirect.answer(addresses, poll.payload.state, "code" to code))
                }
            }
            call.respond(response)
        }
    }

    rateLimit(OAUTH_TOKEN_RATE_LIMIT) {
        post(OAuthPaths.TOKEN) { call.token(store) }

        post(OAuthPaths.REVOKE) {
            call.noStore()
            val form = call.receiveForm() ?: return@post call.respond(HttpStatusCode.UnsupportedMediaType)
            val token = form.single("token")
            val clientId = form.clientId()
            if (token != null && clientId != null) store.revoke(clientId, token)
            call.respond(HttpStatusCode.OK)
        }
    }
}

/**
 * Пути входа из Claude. Сравниваются так же, как их видит маршрутизация Ktor: сегменты раскодированы, пустые пропущены,
 * иначе ограничения обходились бы записью `/%6Fauth/token`.
 */
internal fun ApplicationCall.isConnectorLoginPath(): Boolean {
    val segments = request.path().split('/').filter { it.isNotEmpty() }.map { segment ->
        try {
            segment.decodeURLPart()
        } catch (_: URLDecodeException) {
            return false
        }
    }
    return segments.firstOrNull() == "oauth" || segments.take(2) == listOf("v1", "connector")
}

/** Сжатое тело отклоняется до чтения: иначе килобайты запроса разворачивались бы в памяти в мегабайты. */
internal val ConnectorLoginEncoding = createApplicationPlugin("ConnectorLoginEncoding") {
    onCall { call ->
        val encodings = call.request.headers.getAll(HttpHeaders.ContentEncoding).orEmpty().flatMap { it.split(',') }.map(String::trim)
        if (encodings.any { !it.equals("identity", ignoreCase = true) } && call.isConnectorLoginPath()) {
            throw ApiException(HttpStatusCode.UnsupportedMediaType, ApiErrors.BAD_REQUEST)
        }
    }
}

private fun notFound(): Nothing = throw ApiException(HttpStatusCode.NotFound, ApiErrors.NOT_FOUND)

private fun Route.metadataRoutes(addresses: OAuthAddresses) {
    val resource = buildJsonObject {
        put("resource", addresses.resource)
        putStrings("authorization_servers", addresses.issuer)
        putStrings("bearer_methods_supported", "header")
        put("resource_name", "moneta")
    }
    val server = buildJsonObject {
        put("issuer", addresses.issuer)
        put("authorization_endpoint", addresses.issuer + OAuthPaths.AUTHORIZE)
        put("token_endpoint", addresses.issuer + OAuthPaths.TOKEN)
        put("registration_endpoint", addresses.issuer + OAuthPaths.REGISTER)
        put("revocation_endpoint", addresses.issuer + OAuthPaths.REVOKE)
        putStrings("response_types_supported", "code")
        putStrings("grant_types_supported", GRANT_CODE, GRANT_REFRESH)
        putStrings("token_endpoint_auth_methods_supported", "none")
        putStrings("revocation_endpoint_auth_methods_supported", "none")
        putStrings("code_challenge_methods_supported", "S256")
        putStrings("scopes_supported", SCOPE)
        put("authorization_response_iss_parameter_supported", true)
    }
    get(OAuthPaths.RESOURCE_METADATA + CONNECTOR_PATH) { call.respondJson(resource) }
    get(OAuthPaths.RESOURCE_METADATA) { call.respondJson(resource) }
    get(OAuthPaths.SERVER_METADATA) { call.respondJson(server) }
}

private suspend fun ApplicationCall.register(store: OAuthStore) {
    noStore()
    val body = try {
        Json.parseToJsonElement(receiveText()) as? JsonObject
    } catch (_: SerializationException) {
        null
    } ?: return respondOAuthError(OAuthError.INVALID_CLIENT_METADATA, "The body must be a JSON object")

    val redirectUris = body["redirect_uris"].strings()
    if (redirectUris == null || redirectUris.size !in 1..MAX_REDIRECT_URIS || redirectUris.any { RedirectUri.parse(it) == null }) {
        return respondOAuthError(OAuthError.INVALID_REDIRECT_URI, "Only Claude callback addresses are allowed")
    }
    if (!body.allows("grant_types", GRANT_CODE) || !body.allows("response_types", "code")) {
        return respondOAuthError(OAuthError.INVALID_CLIENT_METADATA, "Only the authorization code flow is supported")
    }

    val client = store.register(redirectUris)
    val response = buildJsonObject {
        put("client_id", client.id)
        put("client_id_issued_at", client.issuedAt / 1_000)
        putStrings("redirect_uris", *redirectUris.toTypedArray())
        put("token_endpoint_auth_method", "none")
        putStrings("grant_types", GRANT_CODE, GRANT_REFRESH)
        putStrings("response_types", "code")
    }
    respondJson(response, HttpStatusCode.Created)
}

private suspend fun ApplicationCall.authorize(addresses: OAuthAddresses, store: OAuthStore, logins: CodeLogins<Authorization>) {
    val query = request.queryParameters
    val clientId = query.clientId()
    val registered = clientId?.let { store.redirectUris(it) }
    val redirect = query.single("redirect_uri")?.let(RedirectUri::parse)
    // Дальше ошибки уходят на адрес возврата, поэтому сам он проверяется первым и без редиректа.
    if (clientId == null || registered == null || redirect == null || registered.none(redirect::matchesRegistered)) {
        return respondPage(HttpStatusCode.BadRequest) { nonce -> errorPage(nonce) }
    }

    val state = query.single("state")?.takeIf { it.length <= MAX_STATE_LENGTH }
    suspend fun refuse(error: OAuthError) {
        noStore()
        response.header("Referrer-Policy", "no-referrer")
        respondRedirect(redirect.answer(addresses, state, "error" to error.code))
    }

    val challenge = query.single("code_challenge")
    val resource = query.single("resource")
    when {
        query.hasRepeated() -> return refuse(OAuthError.INVALID_REQUEST)
        state == null && query.single("state") != null -> return refuse(OAuthError.INVALID_REQUEST)
        query.single("response_type") != "code" -> return refuse(OAuthError.UNSUPPORTED_RESPONSE_TYPE)
        query.single("code_challenge_method") != "S256" -> return refuse(OAuthError.INVALID_REQUEST)
        challenge == null || !CODE_CHALLENGE.matches(challenge) -> return refuse(OAuthError.INVALID_REQUEST)
        resource == null || !addresses.isResource(resource) -> return refuse(OAuthError.INVALID_TARGET)
    }
    if (!store.markOpened(clientId)) return respondPage(HttpStatusCode.BadRequest) { nonce -> errorPage(nonce) }
    val start = logins.start(Authorization(clientId, redirect, challenge, state), clientNetwork())
        ?: return refuse(OAuthError.TEMPORARILY_UNAVAILABLE)
    respondPage(HttpStatusCode.OK) { nonce -> codePage(nonce, start.id, start.code, redirect.host) }
}

private suspend fun ApplicationCall.token(store: OAuthStore) {
    noStore()
    val form = receiveForm()
        ?: return respondOAuthError(OAuthError.INVALID_REQUEST, "Use application/x-www-form-urlencoded", HttpStatusCode.UnsupportedMediaType)
    if (form.hasRepeated()) return respondOAuthError(OAuthError.INVALID_REQUEST, "Repeated parameter")
    val clientId = form.clientId()
    val resource = form.single("resource")
    val result = when (form.single("grant_type")) {
        null -> TokenResult.Refused(OAuthError.INVALID_REQUEST, "Missing grant_type")
        GRANT_CODE -> form.single("code")
            ?.let { store.exchange(CodeExchange(clientId, it, form.single("redirect_uri"), form.single("code_verifier"), resource)) }
            ?: TokenResult.Refused(OAuthError.INVALID_REQUEST, "Missing code")
        GRANT_REFRESH -> form.single("refresh_token")
            ?.let { store.refresh(clientId, it, resource) }
            ?: TokenResult.Refused(OAuthError.INVALID_REQUEST, "Missing refresh_token")
        else -> TokenResult.Refused(OAuthError.UNSUPPORTED_GRANT_TYPE, "Unsupported grant_type")
    }
    when (result) {
        is TokenResult.Refused -> respondOAuthError(
            result.error,
            result.description,
            if (result.error == OAuthError.INVALID_CLIENT) HttpStatusCode.Unauthorized else HttpStatusCode.BadRequest,
        )
        is TokenResult.Issued -> respondJson(
            buildJsonObject {
                put("access_token", result.accessToken)
                put("token_type", "Bearer")
                put("expires_in", OAuthStore.ACCESS_TTL_MILLIS / 1_000)
                put("refresh_token", result.refreshToken)
                put("scope", SCOPE)
            },
        )
    }
}

/** Адрес, на который возвращается браузер; `iss` защищает клиента от подмены сервера (RFC 9207). */
private fun RedirectUri.answer(addresses: OAuthAddresses, state: String?, result: Pair<String, String>): String =
    listOfNotNull(result, state?.let { "state" to it }, "iss" to addresses.issuer)
        .joinToString("&", prefix = "$value?") { (name, text) -> "$name=${text.encodeURLParameter()}" }

/** `null` — тело не `application/x-www-form-urlencoded`. */
private suspend fun ApplicationCall.receiveForm(): Parameters? {
    val isForm = try {
        request.contentType().match(ContentType.Application.FormUrlEncoded)
    } catch (_: BadRequestException) {
        false
    }
    if (!isForm) return null
    return try {
        receiveParameters()
    } catch (_: URLDecodeException) {
        // В тексте исключения — сами параметры: в лог оно уйти не должно.
        throw ApiException(HttpStatusCode.BadRequest, OAuthError.INVALID_REQUEST.code)
    }
}

/** Пустое значение равно отсутствию (RFC 6749, 3.1); повторённый параметр — тоже. */
private fun Parameters.single(name: String): String? = getAll(name)?.singleOrNull()?.takeIf { it.isNotEmpty() }

/** Чужой вид значения равен неизвестному клиенту: до базы он не доходит. */
private fun Parameters.clientId(): String? = single("client_id")?.takeIf(CLIENT_ID::matches)

private fun Parameters.hasRepeated(): Boolean = entries().any { it.value.size > 1 }

private fun JsonElement?.strings(): List<String>? =
    (this as? JsonArray)?.map { element -> (element as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null }

/** Поля нет — значит, по умолчанию (RFC 7591, 2). */
private fun JsonObject.allows(name: String, value: String): Boolean {
    val element = this[name]
    return element == null || element == JsonNull || value in element.strings().orEmpty()
}

private fun JsonObjectBuilder.putStrings(name: String, vararg values: String) {
    putJsonArray(name) { values.forEach { add(JsonPrimitive(it)) } }
}

internal fun ApplicationCall.noStore() {
    response.header(HttpHeaders.CacheControl, "no-store")
    response.header(HttpHeaders.Pragma, "no-cache")
}

private suspend fun ApplicationCall.respondJson(body: JsonObject, status: HttpStatusCode = HttpStatusCode.OK) =
    respondText(body.toString(), ContentType.Application.Json, status)

private suspend fun ApplicationCall.respondOAuthError(
    error: OAuthError,
    description: String,
    status: HttpStatusCode = HttpStatusCode.BadRequest,
) = respondJson(
    buildJsonObject {
        put("error", error.code)
        put("error_description", description)
    },
    status,
)
