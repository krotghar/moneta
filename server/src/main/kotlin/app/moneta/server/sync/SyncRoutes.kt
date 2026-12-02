package app.moneta.server.sync

import app.moneta.server.ApiException
import app.moneta.server.auth.DeviceAuth
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.SyncLimits
import app.moneta.sync.protocol.api.SyncPaths
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post

fun Route.syncRoutes(auth: DeviceAuth, service: SyncService) {
    post(SyncPaths.PUSH) {
        val principal = auth.authenticate(call)
        val request = call.receive<PushRequest>()
        if (request.records.size > SyncLimits.PUSH_MAX_RECORDS) {
            throw ApiException(HttpStatusCode.PayloadTooLarge, ApiErrors.BATCH_TOO_LARGE)
        }
        call.respond(service.push(principal, request.records))
    }

    get(SyncPaths.PULL) {
        val principal = auth.authenticate(call)
        val after = call.request.queryParameters.longParam("after", 0)
        val limit = call.request.queryParameters.longParam("limit", SyncLimits.PULL_DEFAULT_LIMIT.toLong())
            .coerceIn(1, SyncLimits.PULL_MAX_LIMIT.toLong()).toInt()
        call.respond(service.pull(principal, after, limit))
    }
}

fun io.ktor.http.Parameters.longParam(name: String, default: Long): Long {
    val raw = this[name] ?: return default
    val value = raw.toLongOrNull()
    if (value == null || value < 0) throw ApiException(HttpStatusCode.BadRequest, ApiErrors.BAD_REQUEST, "Invalid $name")
    return value
}
