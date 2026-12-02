package app.moneta.server.rates

import app.moneta.server.auth.DeviceAuth
import app.moneta.server.sync.longParam
import app.moneta.sync.protocol.api.SyncLimits
import app.moneta.sync.protocol.api.SyncPaths
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

fun Route.ratesRoutes(auth: DeviceAuth, repository: RatesRepository) {
    get(SyncPaths.RATES) {
        auth.authenticate(call)
        val after = call.request.queryParameters.longParam("after", 0)
        val limit = call.request.queryParameters.longParam("limit", SyncLimits.PULL_DEFAULT_LIMIT.toLong())
            .coerceIn(1, SyncLimits.PULL_MAX_LIMIT.toLong()).toInt()
        call.respond(repository.page(after, limit))
    }
}
