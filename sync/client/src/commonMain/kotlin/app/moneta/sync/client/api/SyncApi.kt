package app.moneta.sync.client.api

import app.moneta.sync.protocol.api.ApiError
import app.moneta.sync.protocol.api.ConnectorLoginCodeRequest
import app.moneta.sync.protocol.api.ConnectorLoginInspectResponse
import app.moneta.sync.protocol.api.CreateFamilyRequest
import app.moneta.sync.protocol.api.CreateInviteResponse
import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.JoinRequest
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.RatesResponse
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.SyncHeaders
import app.moneta.sync.protocol.api.SyncJson
import app.moneta.sync.protocol.api.SyncLimits
import app.moneta.sync.protocol.api.SyncPaths
import app.moneta.sync.protocol.api.WebLoginCodeRequest
import app.moneta.sync.protocol.api.WebLoginInspectResponse
import app.moneta.sync.protocol.api.WebLoginStartRequest
import app.moneta.sync.protocol.api.WebLoginStartResponse
import app.moneta.sync.protocol.api.WebLoginStatusResponse
import app.moneta.sync.protocol.api.ReportLinkResponse
import app.moneta.sync.protocol.api.ReportLoginApproveRequest
import io.ktor.client.HttpClient
import io.ktor.client.plugins.compression.compress
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlin.coroutines.cancellation.CancellationException

/** The server answered with an error ([status], [error] from `ApiError`). */
class SyncApiException(val status: Int, val error: String?, message: String? = null) :
    Exception("HTTP $status ${error.orEmpty()} ${message.orEmpty()}".trim())

/** No answer from the server (network, TLS, timeout) or an unreadable one. */
class SyncNetworkException(cause: Throwable) : Exception(cause.message, cause)

/** HTTP client of `protocol.md` §3. [server] is the base URL (`https://host`), without a trailing slash. */
interface SyncApi {
    suspend fun createFamily(server: String, bootstrapSecret: String, request: CreateFamilyRequest): SessionResponse
    suspend fun join(server: String, request: JoinRequest): SessionResponse
    suspend fun family(server: String, token: String): FamilyResponse
    suspend fun createInvite(server: String, token: String): CreateInviteResponse
    suspend fun revokeDevice(server: String, token: String, deviceId: String)
    suspend fun push(server: String, token: String, request: PushRequest): PushResponse
    suspend fun pull(server: String, token: String, after: Long, limit: Int): PullResponse
    suspend fun rates(server: String, token: String, after: Long, limit: Int): RatesResponse
    suspend fun reportLink(server: String, token: String): ReportLinkResponse
    suspend fun approveReportLogin(server: String, token: String, request: ReportLoginApproveRequest)
    suspend fun inspectWebLogin(server: String, token: String, request: WebLoginCodeRequest): WebLoginInspectResponse
    suspend fun approveWebLogin(server: String, token: String, request: WebLoginCodeRequest)
    suspend fun inspectConnectorLogin(server: String, token: String, request: ConnectorLoginCodeRequest): ConnectorLoginInspectResponse
    suspend fun approveConnectorLogin(server: String, token: String, request: ConnectorLoginCodeRequest)
    suspend fun startWebLogin(server: String, request: WebLoginStartRequest): WebLoginStartResponse
    suspend fun webLoginStatus(server: String, id: String): WebLoginStatusResponse

    /** The sign-in this browser keeps in its cookie; 401 — none. */
    suspend fun webSession(server: String): SessionResponse
}

class KtorSyncApi(private val http: HttpClient) : SyncApi {

    override suspend fun createFamily(server: String, bootstrapSecret: String, request: CreateFamilyRequest) =
        call(SessionResponse.serializer()) {
            http.post(server + SyncPaths.FAMILIES) {
                common(null)
                header(SyncHeaders.BOOTSTRAP_SECRET, bootstrapSecret)
                json(SyncJson.encodeToString(CreateFamilyRequest.serializer(), request))
            }
        }

    override suspend fun join(server: String, request: JoinRequest) = call(SessionResponse.serializer()) {
        http.post(server + SyncPaths.JOIN) {
            common(null)
            json(SyncJson.encodeToString(JoinRequest.serializer(), request))
        }
    }

    override suspend fun family(server: String, token: String) = call(FamilyResponse.serializer()) {
        http.get(server + SyncPaths.FAMILY) { common(token) }
    }

    override suspend fun createInvite(server: String, token: String) = call(CreateInviteResponse.serializer()) {
        http.post(server + SyncPaths.INVITES) { common(token) }
    }

    override suspend fun revokeDevice(server: String, token: String, deviceId: String) {
        call<Unit>(null) { http.delete(server + SyncPaths.device(deviceId)) { common(token) } }
    }

    override suspend fun push(server: String, token: String, request: PushRequest) = call(PushResponse.serializer()) {
        http.post(server + SyncPaths.PUSH) {
            common(token)
            json(SyncJson.encodeToString(PushRequest.serializer(), request))
            if (compressPushOnPlatform) compress("gzip")
        }
    }

    override suspend fun pull(server: String, token: String, after: Long, limit: Int) = call(PullResponse.serializer()) {
        http.get(server + SyncPaths.PULL) {
            common(token)
            parameter("after", after)
            parameter("limit", limit)
        }
    }

    override suspend fun rates(server: String, token: String, after: Long, limit: Int) = call(RatesResponse.serializer()) {
        http.get(server + SyncPaths.RATES) {
            common(token)
            parameter("after", after)
            parameter("limit", limit)
        }
    }

    override suspend fun reportLink(server: String, token: String) = call(ReportLinkResponse.serializer()) {
        http.post(server + SyncPaths.REPORT_LINK) { common(token) }
    }

    override suspend fun approveReportLogin(server: String, token: String, request: ReportLoginApproveRequest) {
        call<Unit>(null) {
            http.post(server + SyncPaths.REPORT_LOGIN_APPROVE) {
                common(token)
                json(SyncJson.encodeToString(ReportLoginApproveRequest.serializer(), request))
            }
        }
    }

    override suspend fun inspectWebLogin(server: String, token: String, request: WebLoginCodeRequest) =
        call(WebLoginInspectResponse.serializer()) {
            http.post(server + SyncPaths.WEB_LOGIN_INSPECT) {
                common(token)
                json(SyncJson.encodeToString(WebLoginCodeRequest.serializer(), request))
            }
        }

    override suspend fun approveWebLogin(server: String, token: String, request: WebLoginCodeRequest) {
        call<Unit>(null) {
            http.post(server + SyncPaths.WEB_LOGIN_APPROVE) {
                common(token)
                json(SyncJson.encodeToString(WebLoginCodeRequest.serializer(), request))
            }
        }
    }

    override suspend fun inspectConnectorLogin(server: String, token: String, request: ConnectorLoginCodeRequest) =
        call(ConnectorLoginInspectResponse.serializer()) {
            http.post(server + SyncPaths.CONNECTOR_LOGIN_INSPECT) {
                common(token)
                json(SyncJson.encodeToString(ConnectorLoginCodeRequest.serializer(), request))
            }
        }

    override suspend fun approveConnectorLogin(server: String, token: String, request: ConnectorLoginCodeRequest) {
        call<Unit>(null) {
            http.post(server + SyncPaths.CONNECTOR_LOGIN_APPROVE) {
                common(token)
                json(SyncJson.encodeToString(ConnectorLoginCodeRequest.serializer(), request))
            }
        }
    }

    override suspend fun startWebLogin(server: String, request: WebLoginStartRequest) =
        call(WebLoginStartResponse.serializer()) {
            http.post(server + SyncPaths.WEB_LOGIN) {
                common(null)
                json(SyncJson.encodeToString(WebLoginStartRequest.serializer(), request))
            }
        }

    override suspend fun webLoginStatus(server: String, id: String) = call(WebLoginStatusResponse.serializer()) {
        http.get(server + SyncPaths.webLoginStatus(id)) { common(null) }
    }

    override suspend fun webSession(server: String) = call(SessionResponse.serializer()) {
        http.get(server + SyncPaths.WEB_SESSION) { common(null) }
    }

    private fun HttpRequestBuilder.common(token: String?) {
        header(SyncHeaders.PROTOCOL_VERSION, SyncLimits.PROTOCOL_VERSION.toString())
        if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
    }

    private fun HttpRequestBuilder.json(body: String) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private suspend fun <T> call(serializer: KSerializer<T>?, request: suspend () -> HttpResponse): T {
        val response = try {
            request()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SyncNetworkException(e)
        }
        val text = try {
            response.bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SyncNetworkException(e)
        }
        if (!response.status.isSuccess()) {
            val error = runCatching { SyncJson.decodeFromString(ApiError.serializer(), text) }.getOrNull()
            throw SyncApiException(response.status.value, error?.error, error?.message)
        }
        @Suppress("UNCHECKED_CAST")
        if (serializer == null) return Unit as T
        return try {
            SyncJson.decodeFromString(serializer, text)
        } catch (e: SerializationException) {
            throw SyncNetworkException(e)
        } catch (e: IllegalArgumentException) {
            throw SyncNetworkException(e)
        }
    }
}
