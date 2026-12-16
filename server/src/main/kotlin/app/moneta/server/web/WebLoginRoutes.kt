package app.moneta.server.web

import app.moneta.server.ApiException
import app.moneta.server.ServerDeps
import app.moneta.server.auth.AUTH_RATE_LIMIT
import app.moneta.server.auth.CodeLogins
import app.moneta.server.auth.DeviceAuth
import app.moneta.server.auth.insertDevice
import app.moneta.server.db.query
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.DeviceKinds
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.api.SyncPaths
import app.moneta.sync.protocol.api.WebLoginCodeRequest
import app.moneta.sync.protocol.api.WebLoginInspectResponse
import app.moneta.sync.protocol.api.WebLoginStartRequest
import app.moneta.sync.protocol.api.WebLoginStartResponse
import app.moneta.sync.protocol.api.WebLoginStatusResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import java.util.UUID

/**
 * Вход в веб-версию: браузер заводит запрос и показывает код, телефон семьи по коду видит имя браузера и подтверждает,
 * браузер опросом получает новое устройство `web` того же участника с токеном синка.
 */
fun Route.webLoginRoutes(deps: ServerDeps, auth: DeviceAuth, logins: CodeLogins<String>) {
    fun notFound(): Nothing = throw ApiException(HttpStatusCode.NotFound, ApiErrors.NOT_FOUND)

    rateLimit(AUTH_RATE_LIMIT) {
        post(SyncPaths.WEB_LOGIN) {
            val request = call.receive<WebLoginStartRequest>()
            val start = logins.start(cleanWebDeviceName(request.deviceName))
                ?: throw ApiException(HttpStatusCode.ServiceUnavailable, ApiErrors.RATE_LIMITED)
            call.respond(HttpStatusCode.Created, WebLoginStartResponse(start.id, start.code, start.expiresAt))
        }

        post(SyncPaths.WEB_LOGIN_INSPECT) {
            auth.authenticateApp(call)
            val pending = logins.inspect(call.receive<WebLoginCodeRequest>().code) ?: notFound()
            call.respond(WebLoginInspectResponse(pending.payload, pending.expiresAt))
        }

        post(SyncPaths.WEB_LOGIN_APPROVE) {
            val principal = auth.authenticateApp(call)
            if (!logins.approve(call.receive<WebLoginCodeRequest>().code, principal.deviceId)) notFound()
            call.respond(HttpStatusCode.NoContent)
        }
    }

    get(SyncPaths.WEB_LOGIN_STATUS) {
        val response = when (val poll = logins.poll(call.parameters["id"].orEmpty())) {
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
                    insertDevice(c, deps, approver.first, approver.second, approver.third, poll.payload, DeviceKinds.WEB)
                } ?: notFound()
                WebLoginStatusResponse(WebLoginStatusResponse.APPROVED, session)
            }
        }
        call.respond(response)
    }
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
