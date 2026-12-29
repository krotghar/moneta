package app.moneta.server.web

import app.moneta.server.ApiException
import app.moneta.server.ServerDeps
import app.moneta.server.clientNetwork
import app.moneta.server.auth.AUTH_RATE_LIMIT
import app.moneta.server.auth.CodeLogins
import app.moneta.server.auth.DeviceAuth
import app.moneta.server.auth.TokenHasher
import app.moneta.server.auth.insertDevice
import app.moneta.server.auth.rememberWebToken
import app.moneta.server.auth.webCookie
import app.moneta.server.db.query
import app.moneta.server.db.update
import app.moneta.server.millis
import app.moneta.server.ts
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.DeviceKinds
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.SyncHeaders
import app.moneta.sync.protocol.api.SyncPaths
import app.moneta.sync.protocol.api.WebCookieToken
import app.moneta.sync.protocol.api.WebLoginCodeRequest
import app.moneta.sync.protocol.api.WebLoginInspectResponse
import app.moneta.sync.protocol.api.WebLoginStartRequest
import app.moneta.sync.protocol.api.WebLoginStartResponse
import app.moneta.sync.protocol.api.WebLoginStatusResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import java.util.UUID

/**
 * Вход в веб-версию: браузер заводит запрос и показывает код, телефон семьи по коду видит имя браузера и подтверждает,
 * браузер опросом получает новое устройство `web` того же участника. Его токен уходит в cookie ([WebLogin.remember]) или,
 * вебу до 1.3.3, в ответ.
 */
fun Route.webLoginRoutes(deps: ServerDeps, auth: DeviceAuth, logins: CodeLogins<WebLogin>) {
    fun notFound(): Nothing = throw ApiException(HttpStatusCode.NotFound, ApiErrors.NOT_FOUND)

    rateLimit(AUTH_RATE_LIMIT) {
        post(SyncPaths.WEB_LOGIN) {
            val request = call.receive<WebLoginStartRequest>()
            val start = logins.start(WebLogin(cleanWebDeviceName(request.deviceName), request.remember), call.clientNetwork())
                ?: throw ApiException(HttpStatusCode.ServiceUnavailable, ApiErrors.RATE_LIMITED)
            call.respond(HttpStatusCode.Created, WebLoginStartResponse(start.id, start.code, start.expiresAt, deps.config.siteUrl))
        }

        post(SyncPaths.WEB_LOGIN_INSPECT) {
            auth.authenticateApp(call)
            val pending = logins.inspect(call.receive<WebLoginCodeRequest>().code) ?: notFound()
            call.respond(WebLoginInspectResponse(pending.payload.deviceName, pending.expiresAt))
        }

        post(SyncPaths.WEB_LOGIN_APPROVE) {
            val principal = auth.authenticateApp(call)
            if (!logins.approve(call.receive<WebLoginCodeRequest>().code, principal.deviceId)) notFound()
            call.respond(HttpStatusCode.NoContent)
        }
    }

    get(SyncPaths.WEB_SESSION) {
        call.requireOwnPage()
        val principal = auth.authenticateBrowser(call)
        call.rememberWebToken(call.webCookie().orEmpty())
        call.respond(
            SessionResponse(
                principal.familyId.toString(), principal.memberId.toString(), principal.deviceId.toString(), principal.role,
                WebCookieToken.of(principal.deviceId.toString()), deps.clock.millis(),
            ),
        )
    }

    get(SyncPaths.WEB_LOGIN_STATUS) {
        val id = call.parameters["id"].orEmpty()
        if (logins.peek(id)?.remember == true) call.requireOwnPage()
        val response = when (val poll = logins.poll(id)) {
            CodeLogins.Poll.Waiting -> WebLoginStatusResponse(WebLoginStatusResponse.PENDING)
            CodeLogins.Poll.Unknown -> notFound()
            is CodeLogins.Poll.Approved -> {
                val session = deps.db.inTx { c ->
                    // Подтвердившее устройство могли отозвать, пока браузер ждал: тогда входа нет. Строка держится до
                    // конца транзакции, чтобы параллельный отзыв не проскочил между проверкой и созданием вкладки.
                    val approver = c.query(
                        """select d.family_id, d.member_id, m.role from device d join member m on m.id = d.member_id
                           where d.id = ? and d.revoked_at is null for share of d""",
                        poll.approverDeviceId,
                    ) { Triple(it.getObject(1, UUID::class.java), it.getObject(2, UUID::class.java), Role.valueOf(it.getString(3))) }
                        .firstOrNull() ?: return@inTx null
                    // Новый вход занимает место прежнего в этом браузере: иначе тот остался бы в списке навсегда.
                    if (poll.payload.remember) {
                        call.webCookie()?.let { old ->
                            c.update(
                                "update device set revoked_at = ? where token_hash = ? and kind = 'web' and revoked_at is null",
                                ts(deps.clock.millis()), TokenHasher.hash(old),
                            )
                        }
                    }
                    insertDevice(
                        c, deps, approver.first, approver.second, approver.third, poll.payload.deviceName, DeviceKinds.WEB, poll.payload.remember,
                    )
                } ?: notFound()
                WebLoginStatusResponse(
                    WebLoginStatusResponse.APPROVED,
                    if (poll.payload.remember) {
                        call.rememberWebToken(session.token)
                        session.copy(token = WebCookieToken.of(session.deviceId))
                    } else {
                        session
                    },
                )
            }
        }
        call.respond(response)
    }
}

class WebLogin(val deviceName: String, val remember: Boolean)

/** Код живёт час (решение пользователя 30.12.2026): запас против подбора посчитан в `server/README.md`. */
const val WEB_CODE_TTL_MILLIS = 60 * 60_000L

/**
 * Запрос от своей страницы: чужая не может добавить заголовок без CORS, которого у сервера нет. Иначе переход по чужой
 * ссылке на опрос подменил бы вход в браузере.
 */
private fun ApplicationCall.requireOwnPage() {
    if (request.headers[SyncHeaders.PROTOCOL_VERSION] == null) throw ApiException(HttpStatusCode.BadRequest, ApiErrors.BAD_REQUEST)
}

private const val MAX_DEVICE_NAME = 60
private const val DEFAULT_DEVICE_NAME = "Браузер"

/** Символы, которые прячут или переставляют текст: управляющие, форматные, разделители строк и абзацев. */
private val HIDDEN_TYPES = setOf(
    Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR,
    Character.PRIVATE_USE, Character.SURROGATE, Character.UNASSIGNED,
).map(Byte::toInt).toSet()

/** Кавычки: имя подставляется в предупреждение в «ёлочках» и не должно из них выходить. */
private const val QUOTES = "«»„“”‟\"'‘’‚‛‹›"

/**
 * Имя от браузера показывается на телефоне внутри предупреждения: без невидимых символов и кавычек, пробелы любого рода —
 * одним пробелом, коротко; пустое — «Браузер».
 */
internal fun cleanWebDeviceName(raw: String): String {
    val visible = StringBuilder()
    raw.codePoints().forEach { cp ->
        when {
            Character.getType(cp) in HIDDEN_TYPES || Character.isWhitespace(cp) || Character.isSpaceChar(cp) -> visible.append(' ')
            Character.isBmpCodePoint(cp) && QUOTES.indexOf(cp.toChar()) >= 0 -> visible.append(' ')
            else -> visible.appendCodePoint(cp)
        }
    }
    val collapsed = visible.toString().split(' ').filter(String::isNotEmpty).joinToString(" ")
    val cut = if (collapsed.codePointCount(0, collapsed.length) > MAX_DEVICE_NAME) {
        collapsed.substring(0, collapsed.offsetByCodePoints(0, MAX_DEVICE_NAME))
    } else {
        collapsed
    }
    return cut.trim().ifEmpty { DEFAULT_DEVICE_NAME }
}
