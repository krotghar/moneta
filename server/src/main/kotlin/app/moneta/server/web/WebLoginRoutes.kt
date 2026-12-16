package app.moneta.server.web

import app.moneta.server.ApiException
import app.moneta.server.ServerDeps
import app.moneta.server.auth.AUTH_RATE_LIMIT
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
 * браузер опросом получает новое устройство `web` того же участника с токеном синка.
 */
fun Route.webLoginRoutes(deps: ServerDeps, auth: DeviceAuth, logins: WebLogins) {
    fun notFound(): Nothing = throw ApiException(HttpStatusCode.NotFound, ApiErrors.NOT_FOUND)

    // Вход подтверждает только приложение: вкладка не размножает себя без телефона.
    suspend fun appDevice(call: ApplicationCall) = auth.authenticate(call).also {
        if (it.kind != DeviceKinds.APP) throw ApiException(HttpStatusCode.Forbidden, ApiErrors.FORBIDDEN)
    }

    rateLimit(AUTH_RATE_LIMIT) {
        post(SyncPaths.WEB_LOGIN) {
            val request = call.receive<WebLoginStartRequest>()
            val start = logins.start(WebLogins.cleanDeviceName(request.deviceName))
                ?: throw ApiException(HttpStatusCode.ServiceUnavailable, ApiErrors.RATE_LIMITED)
            call.respond(HttpStatusCode.Created, WebLoginStartResponse(start.id, start.code, start.expiresAt))
        }

        post(SyncPaths.WEB_LOGIN_INSPECT) {
            appDevice(call)
            val pending = logins.inspect(call.receive<WebLoginCodeRequest>().code) ?: notFound()
            call.respond(WebLoginInspectResponse(pending.deviceName, pending.expiresAt))
        }

        post(SyncPaths.WEB_LOGIN_APPROVE) {
            val principal = appDevice(call)
            if (!logins.approve(call.receive<WebLoginCodeRequest>().code, principal.deviceId)) notFound()
            call.respond(HttpStatusCode.NoContent)
        }
    }

    get(SyncPaths.WEB_LOGIN_STATUS) {
        val response = when (val poll = logins.poll(call.parameters["id"].orEmpty())) {
            WebLogins.Poll.Waiting -> WebLoginStatusResponse(WebLoginStatusResponse.PENDING)
            WebLogins.Poll.Unknown -> notFound()
            is WebLogins.Poll.Approved -> {
                val session = deps.db.inTx { c ->
                    // Подтвердившее устройство могли отозвать, пока браузер ждал: тогда входа нет.
                    val approver = c.query(
                        """select d.family_id, d.member_id, m.role from device d join member m on m.id = d.member_id
                           where d.id = ? and d.revoked_at is null""",
                        poll.approverDeviceId,
                    ) { Triple(it.getObject(1, UUID::class.java), it.getObject(2, UUID::class.java), Role.valueOf(it.getString(3))) }
                        .firstOrNull() ?: return@inTx null
                    insertDevice(c, deps, approver.first, approver.second, approver.third, poll.deviceName, DeviceKinds.WEB)
                } ?: notFound()
                WebLoginStatusResponse(WebLoginStatusResponse.APPROVED, session)
            }
        }
        call.respond(response)
    }
}
