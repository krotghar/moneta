package app.moneta.connector.replica

import app.moneta.connector.ConnectorAccessRevokedException
import app.moneta.connector.ConnectorBackend
import app.moneta.connector.ConnectorPrincipal
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.api.SyncNetworkException
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.RejectReason
import app.moneta.sync.protocol.merge.EntityType
import org.slf4j.LoggerFactory
import java.lang.reflect.Proxy
import java.sql.SQLException
import kotlin.coroutines.cancellation.CancellationException

private val log = LoggerFactory.getLogger("app.moneta.connector")

/** Запись, которую сервер не принял; `detail` отказа не берётся: в нём может быть содержимое записи. */
internal data class RejectedRecord(val type: EntityType, val reason: RejectReason)

/** Всё, чего реплика не зовёт (вход, приглашения), бросает; новые методы [SyncApi] не ломают сборку. */
private fun unsupportedSyncApi(): SyncApi = Proxy.newProxyInstance(
    SyncApi::class.java.classLoader,
    arrayOf(SyncApi::class.java),
) { _, method, _ -> throw UnsupportedOperationException(method.name) } as SyncApi

/** Синк реплики без сети и токена: вызовы идут прямо в [ConnectorBackend] от имени [principal]. */
internal class InProcessSyncApi(
    private val principal: ConnectorPrincipal,
    private val backend: ConnectorBackend,
) : SyncApi by unsupportedSyncApi() {

    /** Сколько записей отправлено и что из них отклонено с последнего [resetPush]. */
    var pushed = 0
        private set
    val rejected = mutableListOf<RejectedRecord>()

    fun resetPush() {
        pushed = 0
        rejected.clear()
    }

    override suspend fun push(server: String, token: String, request: PushRequest): PushResponse {
        pushed += request.records.size
        val response = call { backend.push(principal, request.records) }
        rejected += response.rejected.map { RejectedRecord(it.type, it.reason) }
        return response
    }

    override suspend fun pull(server: String, token: String, after: Long, limit: Int) = call { backend.pull(principal, after, limit) }

    override suspend fun rates(server: String, token: String, after: Long, limit: Int) = call { backend.rates(principal, after, limit) }

    override suspend fun family(server: String, token: String) = call { backend.family(principal) }

    private suspend fun <T> call(block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: ConnectorAccessRevokedException) {
        throw SyncApiException(401, ApiErrors.DEVICE_REVOKED)
    } catch (e: Exception) {
        val state = generateSequence<Throwable>(e) { it.cause }.take(10).filterIsInstance<SQLException>().firstOrNull()?.sqlState
        // Без текста: в нём может быть содержимое записи.
        log.warn("Backend call failed: {} {}", e.javaClass.simpleName, state.orEmpty())
        throw SyncNetworkException(e)
    }
}
