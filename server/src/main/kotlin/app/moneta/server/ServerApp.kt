package app.moneta.server

import app.moneta.connector.connector
import app.moneta.server.auth.AUTH_RATE_LIMIT
import app.moneta.server.auth.CodeLogins
import app.moneta.server.auth.DeviceAuth
import app.moneta.server.connector.ServerConnectorBackend
import app.moneta.server.auth.authRoutes
import app.moneta.server.db.isDbUnavailable
import app.moneta.server.rates.RatesJob
import app.moneta.server.rates.RatesRepository
import app.moneta.server.rates.ratesRoutes
import app.moneta.server.auth.secretMatches
import app.moneta.server.report.REPORT_READ_RATE_LIMIT
import app.moneta.server.report.REPORT_RATE_LIMIT
import app.moneta.server.report.ReportAccess
import app.moneta.server.report.ReportPaths
import app.moneta.server.report.ReportVideos
import app.moneta.server.report.reportRoutes
import app.moneta.server.oauth.ConnectorTokenVerifierKey
import app.moneta.server.oauth.ConnectorLoginEncoding
import app.moneta.server.oauth.OAUTH_BODY_LIMIT_BYTES
import app.moneta.server.oauth.OAUTH_LOGIN_LIMIT
import app.moneta.server.oauth.OAUTH_LOGIN_RATE_LIMIT
import app.moneta.server.oauth.OAUTH_REGISTER_LIMIT
import app.moneta.server.oauth.OAUTH_REGISTER_RATE_LIMIT
import app.moneta.server.oauth.OAUTH_STATUS_LIMIT
import app.moneta.server.oauth.OAUTH_STATUS_RATE_LIMIT
import app.moneta.server.oauth.OAUTH_TOKEN_LIMIT
import app.moneta.server.oauth.OAUTH_TOKEN_RATE_LIMIT
import app.moneta.server.oauth.OAuthAddresses
import app.moneta.server.oauth.OAuthStore
import app.moneta.server.oauth.OAuthTokenVerifier
import app.moneta.server.oauth.isConnectorLoginPath
import app.moneta.server.oauth.oauthRoutes
import app.moneta.server.web.WEB_CODE_TTL_MILLIS
import app.moneta.server.web.webLoginRoutes
import app.moneta.server.sync.SyncService
import app.moneta.server.sync.syncRoutes
import app.moneta.sync.protocol.api.ApiError
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.SyncJson
import app.moneta.sync.protocol.api.SyncHeaders
import app.moneta.sync.protocol.api.SyncLimits
import app.moneta.sync.protocol.api.SyncPaths
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationStarted
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.calllogging.processingTimeMillis
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.CompressionConfig
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.plugins.compression.identity
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.contentType
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.nio.file.Path
import org.slf4j.LoggerFactory
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Лимит действует и на сжатое тело, и на распакованное. */
internal const val BODY_LIMIT_BYTES = 8L * 1024 * 1024

fun Application.module(deps: ServerDeps, historyPause: Duration = 5.seconds) {
    val log = LoggerFactory.getLogger("app.moneta.server")
    install(ContentNegotiation) { json(SyncJson) }
    install(XForwardedHeaders) { useLastProxy() }
    install(ProtocolVersion)
    install(CallLogging) {
        // Свой формат: стандартный пишет адрес редиректа, а в нём `state` клиента.
        format { call ->
            "${call.request.httpMethod.value} ${call.request.path()} - ${call.response.status()?.value} in ${call.processingTimeMillis()}ms"
        }
    }
    if (deps.config.connectorEnabled) install(ConnectorLoginEncoding)
    install(RequestBodyLimit) {
        bodyLimit { call ->
            if (call.isConnectorLoginPath()) {
                OAUTH_BODY_LIMIT_BYTES
            } else if (call.request.path() == ReportPaths.REPORTS && call.request.contentType().match(ContentType.MultiPart.FormData)) {
                // Видео в multipart-отчёте: до своего лимита плюс запас под текст, скриншоты и служебные байты.
                deps.config.reportVideoMaxBytes + BODY_LIMIT_BYTES
            } else {
                BODY_LIMIT_BYTES
            }
        }
    }
    install(Compression) {
        mode = CompressionConfig.Mode.DecompressRequest
        gzip()
        identity()
        maxDecodedContentLength = BODY_LIMIT_BYTES
        maxEncodingChainLength = 1
    }
    val reportAccess = ReportAccess(deps.db, deps.config.reportCodes, deps.config.bootstrapSecret, deps.clock, deps.tokens)
    install(RateLimit) {
        register(AUTH_RATE_LIMIT) {
            rateLimiter(limit = deps.config.authRateLimitPerMinute, refillPeriod = 1.minutes)
            requestKey { it.clientNetwork() }
        }
        listOf(
            OAUTH_REGISTER_RATE_LIMIT to OAUTH_REGISTER_LIMIT,
            OAUTH_LOGIN_RATE_LIMIT to OAUTH_LOGIN_LIMIT,
            OAUTH_STATUS_RATE_LIMIT to OAUTH_STATUS_LIMIT,
            OAUTH_TOKEN_RATE_LIMIT to OAUTH_TOKEN_LIMIT,
        ).forEach { (name, limit) ->
            register(name) {
                rateLimiter(limit = limit, refillPeriod = 1.minutes)
                requestKey { it.clientNetwork() }
            }
        }
        register(REPORT_RATE_LIMIT) {
            rateLimiter(limit = deps.config.reportFailedAttemptsPerHour, refillPeriod = 1.hours)
            requestKey { it.request.origin.remoteAddress }
            // Считаются только попытки с неверным кодом, ссылкой или входом: защита от перебора, а не от частых отчётов.
            requestWeight { call, _ -> if (reportAccess.reporterOf(call) == null) 1 else 0 }
        }
        register(REPORT_READ_RATE_LIMIT) {
            rateLimiter(limit = deps.config.authRateLimitPerMinute, refillPeriod = 1.minutes)
            requestKey { it.request.origin.remoteAddress }
            // Как у формы: считаются только попытки с неверным секретом, скрипт менеджера качает без лимита.
            requestWeight { call, _ ->
                if (secretMatches(call.request.headers[SyncHeaders.BOOTSTRAP_SECRET].orEmpty(), deps.config.bootstrapSecret)) 0 else 1
            }
        }
    }
    install(StatusPages) {
        status(HttpStatusCode.TooManyRequests) { call, status -> call.respond(status, ApiError(ApiErrors.RATE_LIMITED)) }
        exception<ApiException> { call, e -> call.respond(e.status, ApiError(e.error, e.message?.takeIf { it != e.error })) }
        exception<io.ktor.server.plugins.CannotTransformContentToTypeException> { call, e ->
            call.respondBadRequestOrTooLarge(e)
        }
        exception<BadRequestException> { call, e -> call.respondBadRequestOrTooLarge(e) }
        exception<io.ktor.server.plugins.PayloadTooLargeException> { call, _ ->
            call.respond(HttpStatusCode.PayloadTooLarge, ApiError(ApiErrors.BATCH_TOO_LARGE))
        }
        exception<Throwable> { call, e ->
            if (e is CancellationException) throw e
            if (e.isDbUnavailable()) {
                log.warn("Database unavailable: {} {}", e.javaClass.simpleName, e.message)
                return@exception call.respond(HttpStatusCode.ServiceUnavailable, ApiError(ApiErrors.INTERNAL))
            }
            log.error("Unhandled error", e)
            call.respond(HttpStatusCode.InternalServerError, ApiError(ApiErrors.INTERNAL))
        }
    }

    val auth = DeviceAuth(deps.db, deps.clock)
    val reportVideos = ReportVideos(Path.of(deps.config.reportFilesDir), deps.config.reportVideoMaxBytes)
    val ratesRepository = RatesRepository(deps.db)
    val syncService = SyncService(deps.db, deps.clock)
    routing {
        get(SyncPaths.HEALTH) { call.respondText("""{"status":"ok"}""", ContentType.Application.Json) }
        authRoutes(deps, auth)
        syncRoutes(auth, syncService)
        ratesRoutes(auth, ratesRepository)
        reportRoutes(deps, auth, reportAccess, reportVideos)
        webLoginRoutes(deps, auth, CodeLogins(deps.clock, ttlMillis = WEB_CODE_TTL_MILLIS))
        if (deps.config.connectorEnabled) {
            val addresses = OAuthAddresses(deps.config.connectorUrl)
            this@module.attributes.put(ConnectorTokenVerifierKey, OAuthTokenVerifier(deps.db, deps.clock, addresses))
            oauthRoutes(auth, addresses, OAuthStore(deps.db, deps.clock, deps.tokens, addresses), CodeLogins(deps.clock))
        }
    }

    if (deps.config.connectorEnabled) {
        val verifier = deps.connectorVerifier ?: attributes[ConnectorTokenVerifierKey]
        connector(deps.config.connectorUrl, verifier, ServerConnectorBackend(deps.db, syncService, ratesRepository), deps.clock)
    }

    val sources = deps.rates
    if (deps.config.ratesEnabled && sources != null) {
        val job = RatesJob(sources, ratesRepository, deps.db, deps.clock, historyPause)
        monitor.subscribe(ApplicationStarted) {
            launch {
                while (true) {
                    // История грузится в этой же корутине: при двух писателях клиент по курсору ревизий пропустил бы строки.
                    job.cycle()
                    delay(REFRESH_PERIOD)
                }
            }
        }
    }
}

/** The size guard of a gzip body fires inside the body reader, so the 413 may arrive wrapped in a 400. */
private suspend fun ApplicationCall.respondBadRequestOrTooLarge(e: Throwable) {
    if (e.isTooLarge()) respond(HttpStatusCode.PayloadTooLarge, ApiError(ApiErrors.BATCH_TOO_LARGE))
    else respond(HttpStatusCode.BadRequest, ApiError(ApiErrors.BAD_REQUEST))
}

private val REFRESH_PERIOD = 3.hours

/** Версия протокола: свою отдаём в каждом ответе; запрос с другой версией — 426 `unsupported_version`. */
private val ProtocolVersion = createApplicationPlugin("ProtocolVersion") {
    onCall { call ->
        call.response.headers.append(SyncHeaders.PROTOCOL_VERSION, SyncLimits.PROTOCOL_VERSION.toString())
        val requested = call.request.headers[SyncHeaders.PROTOCOL_VERSION]
        if (requested != null && requested.trim() != SyncLimits.PROTOCOL_VERSION.toString()) {
            throw ApiException(HttpStatusCode.UpgradeRequired, ApiErrors.UNSUPPORTED_VERSION, "Supported protocol version: ${SyncLimits.PROTOCOL_VERSION}")
        }
    }
}
