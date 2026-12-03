package app.moneta.server.report

import app.moneta.server.ApiException
import app.moneta.server.ServerDeps
import app.moneta.server.auth.AUTH_RATE_LIMIT
import app.moneta.server.auth.DeviceAuth
import app.moneta.server.auth.checkBootstrapSecret
import app.moneta.server.db.query
import app.moneta.server.db.update
import app.moneta.server.millis
import app.moneta.server.ts
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.ReportLoginApproveRequest
import app.moneta.sync.protocol.api.SyncPaths
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import java.util.Base64

val REPORT_RATE_LIMIT = RateLimitName("reports")
val REPORT_READ_RATE_LIMIT = RateLimitName("reports-read")

object ReportPaths {
    const val REPORTS = "/v1/reports"
    const val SCREENSHOT = "/v1/reports/{id}/screenshots/{n}"
    const val REPORT = "/v1/reports/{id}"
    const val WHOAMI = "/v1/reports/link/whoami"
    const val LOGIN = "/v1/reports/login"
    const val LOGIN_STATUS = "/v1/reports/login/{id}"
    const val CODE_HEADER = "X-Report-Code"
    const val TOKEN_HEADER = "X-Report-Token"
    const val SESSION_HEADER = "X-Report-Session"
}

object ReportLimits {
    const val MAX_SCREENSHOTS = 3
    const val MAX_SCREENSHOT_BYTES = 1_500_000
    const val MAX_TEXT = 5_000
    const val MAX_SHORT_TEXT = 200
    const val PAGE_SIZE = 100
}

@Serializable
data class CreateReportRequest(
    val what: String,
    val steps: String = "",
    val appVersion: String = "",
    /** base64 картинок JPEG/PNG/WebP. */
    val screenshots: List<String> = emptyList(),
)

@Serializable
data class CreateReportResponse(val id: Long)

@Serializable
data class ScreenshotDto(val n: Int, val mime: String, val size: Int)

@Serializable
data class ReportDto(
    val id: Long,
    val createdAt: Long,
    val what: String,
    val steps: String,
    val appVersion: String,
    val reporter: String,
    val screenshots: List<ScreenshotDto>,
)

@Serializable
data class ReportsResponse(val reports: List<ReportDto>)

/** [session] — продлённый вход, если пришёл вход и его пора продлить. */
@Serializable
data class WhoamiResponse(val reporter: String, val session: String? = null)

@Serializable
data class LoginStartResponse(val id: String, val code: String, val expiresAt: Long)

@Serializable
data class LoginStatusResponse(val status: String, val session: String? = null, val reporter: String? = null) {
    companion object {
        const val PENDING = "pending"
        const val APPROVED = "approved"
    }
}

private class Screenshot(val mime: String, val data: ByteArray)

/**
 * Форма баг-репорта: приём под личным кодом из `MONETA_REPORT_CODES`, одноразовой ссылкой, которую устройство семьи
 * берёт под своим токеном, или входом на сайт, подтверждённым из приложения (кто сообщил — по коду или «участник
 * (устройство)»); чтение и удаление — под секретом бутстрапа.
 */
fun Route.reportRoutes(deps: ServerDeps, auth: DeviceAuth, access: ReportAccess) {
    val db = deps.db
    val config = deps.config

    suspend fun requireReporter(call: ApplicationCall): String =
        access.reporterOf(call) ?: throw ApiException(HttpStatusCode.Forbidden, ApiErrors.FORBIDDEN)

    fun requireReader(call: ApplicationCall) = checkBootstrapSecret(call, config.bootstrapSecret)

    fun tooBusy(): Nothing = throw ApiException(HttpStatusCode.ServiceUnavailable, ApiErrors.RATE_LIMITED)

    post(SyncPaths.REPORT_LINK) {
        val principal = auth.authenticate(call)
        val reporter = access.deviceReporter(principal.deviceId) ?: throw ApiException(HttpStatusCode.Unauthorized, ApiErrors.UNAUTHORIZED)
        call.respond(access.links.issue(reporter, principal.deviceId) ?: tooBusy())
    }

    rateLimit(AUTH_RATE_LIMIT) {
        post(ReportPaths.LOGIN) {
            val start = access.logins.start() ?: tooBusy()
            call.respond(HttpStatusCode.Created, LoginStartResponse(start.id, start.code, start.expiresAt))
        }

        post(SyncPaths.REPORT_LOGIN_APPROVE) {
            val principal = auth.authenticate(call)
            val request = call.receive<ReportLoginApproveRequest>()
            if (!access.logins.approve(request.id, request.code, principal.deviceId)) {
                throw ApiException(HttpStatusCode.NotFound, ApiErrors.NOT_FOUND)
            }
            call.respond(HttpStatusCode.NoContent)
        }
    }

    get(ReportPaths.LOGIN_STATUS) {
        val id = call.parameters["id"].orEmpty()
        val response = when (val poll = access.logins.poll(id)) {
            ReportLogins.Poll.Pending -> LoginStatusResponse(LoginStatusResponse.PENDING)
            ReportLogins.Poll.Unknown -> throw ApiException(HttpStatusCode.NotFound, ApiErrors.NOT_FOUND)
            is ReportLogins.Poll.Approved -> {
                val reporter = access.deviceReporter(poll.deviceId) ?: throw ApiException(HttpStatusCode.NotFound, ApiErrors.NOT_FOUND)
                LoginStatusResponse(LoginStatusResponse.APPROVED, access.sessions.issue(poll.deviceId), reporter)
            }
        }
        call.respond(response)
    }

    rateLimit(REPORT_RATE_LIMIT) {
        get(ReportPaths.WHOAMI) {
            val reporter = requireReporter(call)
            val refreshed = call.request.headers[ReportPaths.SESSION_HEADER]
                ?.let(access.sessions::verify)
                ?.takeIf(access.sessions::needsRefresh)
                ?.let { access.sessions.issue(it.deviceId) }
            call.respond(WhoamiResponse(reporter, refreshed))
        }

        post(ReportPaths.REPORTS) {
            requireReporter(call)
            val request = call.receive<CreateReportRequest>()
            val what = request.what.trim().take(ReportLimits.MAX_TEXT)
            if (what.isEmpty()) throw ApiException(HttpStatusCode.BadRequest, ApiErrors.BAD_REQUEST, "Empty description")
            if (request.screenshots.size > ReportLimits.MAX_SCREENSHOTS) {
                throw ApiException(HttpStatusCode.BadRequest, ApiErrors.BAD_REQUEST, "Too many screenshots")
            }
            val screenshots = request.screenshots.map(::decodeScreenshot)
            // Ссылка гасится до записи: из одновременных отправок по одной ссылке проходит одна.
            val linkToken = call.request.headers[ReportPaths.TOKEN_HEADER]
            val reporter = if (linkToken != null) access.links.take(linkToken) else access.reporterOf(call)
            if (reporter == null) throw ApiException(HttpStatusCode.Forbidden, ApiErrors.FORBIDDEN)
            val id = db.inTx { c ->
                val id = c.query(
                    "insert into bug_report (created_at, what, steps, app_version, reporter) values (?, ?, ?, ?, ?) returning id",
                    ts(deps.clock.millis()),
                    what,
                    request.steps.trim().take(ReportLimits.MAX_TEXT),
                    request.appVersion.trim().take(ReportLimits.MAX_SHORT_TEXT),
                    reporter,
                ) { it.getLong(1) }.single()
                screenshots.forEachIndexed { i, s ->
                    c.update("insert into bug_report_screenshot (report_id, n, mime, data) values (?, ?, ?, ?)", id, i + 1, s.mime, s.data)
                }
                id
            }
            call.respond(HttpStatusCode.Created, CreateReportResponse(id))
        }
    }

    rateLimit(REPORT_READ_RATE_LIMIT) {
        get(ReportPaths.REPORTS) {
            requireReader(call)
            val since = call.request.queryParameters["since"]?.let {
                it.toLongOrNull() ?: throw ApiException(HttpStatusCode.BadRequest, ApiErrors.BAD_REQUEST, "Invalid since")
            } ?: 0L
            val reports = db.inTx { c ->
                val rows = c.query(
                    "select id, created_at, what, steps, app_version, reporter from bug_report where id > ? order by id limit ?",
                    since, ReportLimits.PAGE_SIZE,
                ) { rs ->
                    ReportDto(
                        rs.getLong(1), rs.getTimestamp(2).time, rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), emptyList(),
                    )
                }
                if (rows.isEmpty()) return@inTx rows
                val shots = c.query(
                    "select report_id, n, mime, length(data) from bug_report_screenshot where report_id between ? and ? order by report_id, n",
                    rows.first().id, rows.last().id,
                ) { it.getLong(1) to ScreenshotDto(it.getInt(2), it.getString(3), it.getInt(4)) }
                    .groupBy({ it.first }, { it.second })
                rows.map { it.copy(screenshots = shots[it.id].orEmpty()) }
            }
            call.respond(ReportsResponse(reports))
        }

        get(ReportPaths.SCREENSHOT) {
            requireReader(call)
            val id = call.parameters["id"]?.toLongOrNull()
            val n = call.parameters["n"]?.toIntOrNull()
            val shot = if (id == null || n == null) {
                null
            } else {
                db.inTx { c ->
                    c.query("select mime, data from bug_report_screenshot where report_id = ? and n = ?", id, n) {
                        Screenshot(it.getString(1), it.getBytes(2))
                    }.singleOrNull()
                }
            } ?: throw ApiException(HttpStatusCode.NotFound, ApiErrors.NOT_FOUND)
            call.respondBytes(shot.data, ContentType.parse(shot.mime))
        }

        delete(ReportPaths.REPORT) {
            requireReader(call)
            val id = call.parameters["id"]?.toLongOrNull() ?: throw ApiException(HttpStatusCode.NotFound, ApiErrors.NOT_FOUND)
            val deleted = db.inTx { c -> c.update("delete from bug_report where id = ?", id) }
            if (deleted == 0) throw ApiException(HttpStatusCode.NotFound, ApiErrors.NOT_FOUND)
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

private fun decodeScreenshot(base64: String): Screenshot {
    // base64 длиннее исходника в 4/3 раза — отсекаем до декодирования.
    if (base64.length > ReportLimits.MAX_SCREENSHOT_BYTES / 3 * 4 + 4) {
        throw ApiException(HttpStatusCode.PayloadTooLarge, ApiErrors.BATCH_TOO_LARGE, "Screenshot too large")
    }
    val data = try {
        Base64.getDecoder().decode(base64)
    } catch (_: IllegalArgumentException) {
        throw ApiException(HttpStatusCode.BadRequest, ApiErrors.BAD_REQUEST, "Invalid screenshot")
    }
    if (data.size > ReportLimits.MAX_SCREENSHOT_BYTES) {
        throw ApiException(HttpStatusCode.PayloadTooLarge, ApiErrors.BATCH_TOO_LARGE, "Screenshot too large")
    }
    val mime = imageMime(data) ?: throw ApiException(HttpStatusCode.BadRequest, ApiErrors.BAD_REQUEST, "Unsupported image")
    return Screenshot(mime, data)
}

private fun imageMime(data: ByteArray): String? {
    fun at(i: Int, vararg bytes: Int) = data.size >= i + bytes.size && bytes.indices.all { data[i + it] == bytes[it].toByte() }
    return when {
        at(0, 0xFF, 0xD8, 0xFF) -> "image/jpeg"
        at(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> "image/png"
        at(0, 0x52, 0x49, 0x46, 0x46) && at(8, 0x57, 0x45, 0x42, 0x50) -> "image/webp"
        else -> null
    }
}
