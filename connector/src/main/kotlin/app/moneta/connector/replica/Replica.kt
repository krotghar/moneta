package app.moneta.connector.replica

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.database.MonetaDatabase
import app.moneta.connector.ConnectorBackend
import app.moneta.connector.ConnectorPrincipal
import app.moneta.connector.tool.RequestIdGenerator
import app.moneta.sync.client.InMemorySyncTokenStore
import app.moneta.sync.client.ServerRatesAdapter
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.client.engine.SyncProblem
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.api.SessionResponse
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.Koin
import kotlin.time.Clock
import kotlin.time.Duration

private const val IN_PROCESS = "in-process"

/** Не удалось получить свежие данные. */
internal class RefreshFailedException : Exception()

/** Устройство коннектора отозвано. */
internal class AccessRevokedException : Exception()

/** Сервер отклонил часть отправленного; [sent] — сколько записей было отправлено. */
internal class PushRejectedException(val record: RejectedRecord, val sent: Int) : Exception()

/** До `push` дело не дошло: на сервере ничего не изменилось. */
internal class PushNotSentException : Exception()

/** Нельзя сказать, дошла ли запись до сервера. */
internal class PushUnconfirmedException : Exception()

/**
 * База участника в памяти и синк с сервером внутри процесса. Реплика одноразовая: если на ней осталось хоть что-то
 * неотправленное или отклонённое, пул закрывает её вместе с этим, и следующий вызов собирает новую с сервера.
 */
internal class Replica(
    private val principal: ConnectorPrincipal,
    backend: ConnectorBackend,
    private val clock: Clock,
    /** Очередь первых загрузок, общая для всех реплик. */
    private val loading: Semaphore,
    private val loadTimeout: Duration,
) {
    private val platform = InMemoryDatabasePlatform()
    val ids = RequestIdGenerator()
    private val graph = replicaGraph(platform, clock, ids)
    val koin: Koin get() = graph.koin
    private val api = InProcessSyncApi(principal, backend)
    private val engine = SyncEngine(
        koin.get(), koin.get<SqlDriver>(), api, InMemorySyncTokenStore(), clock, platform.dispatcher,
        vacuumMinFreeBytes = Long.MAX_VALUE,
        // Замок свой на реплику: общий processLock заставил бы семьи ждать друг друга.
        lock = Mutex(),
    )

    /** Первая загрузка прошла целиком. */
    private var ready = false
    val cold: Boolean get() = !ready

    var closed = false
        private set

    /** Идёт или не подтвердилась запись: такую реплику пул выбрасывает, даже если по базе она выглядит чистой. */
    private var dirty = false

    /** Дошло ли до `push` при последнем [send] и что сервер из него отклонил. */
    val pushStarted: Boolean get() = api.pushed > 0
    val fullyRejected: Boolean get() = api.pushed > 0 && api.rejected.size == api.pushed
    val partlyRejected: Boolean get() = api.rejected.isNotEmpty() && api.rejected.size < api.pushed

    /** Имя участника по id из последнего ответа о семье. */
    fun memberName(memberId: String): String? = engine.family.value?.members?.firstOrNull { it.id == memberId }?.name

    /** Сколько записей сервера не удалось применить. */
    fun skippedRecords(): Int = ((engine.status.value as? SyncStatus.Connected)?.problem as? SyncProblem.Skipped)?.count ?: 0

    suspend fun refresh() {
        if (!ready) {
            loading.withPermit { withTimeoutOrNull(loadTimeout) { load() } ?: throw RefreshFailedException() }
        } else {
            pullRates()
            requireSynced(engine.syncOnce().ok)
        }
    }

    private suspend fun load() {
        val session = SessionResponse(
            principal.familyId.toString(), principal.memberId.toString(), principal.deviceId.toString(),
            Role.MEMBER, IN_PROCESS, clock.now().toEpochMilliseconds(),
        )
        requireSynced(engine.signIn(IN_PROCESS, session).ok)
        pullRates()
        // Запись курсов попадает в журнал изменений: разобрать его сейчас, чтобы реплика осталась чистой.
        engine.capture()
        ready = true
    }

    /** Перед обработчиком записи; снимают успешный [send] и [abandonWrite]. */
    fun beginWrite() {
        dirty = true
    }

    /** Обработчик отказал до отправки: если он ничего не успел изменить, реплика остаётся в пуле. */
    suspend fun abandonWrite() {
        if (rejectedCount() == 0L && !hasUnsentChanges()) dirty = false
    }

    /** Отправляет локальные правки и проверяет, что сервер принял все. */
    suspend fun send() {
        api.resetPush()
        engine.syncOnce()
        api.rejected.firstOrNull()?.let { throw PushRejectedException(it, api.pushed) }
        // Итог всего цикла не годится: после принятого push мог упасть второй pull.
        if (rejectedCount() == 0L && !hasUnsentChanges()) {
            dirty = false
            return
        }
        if (engine.status.value is SyncStatus.Revoked) throw AccessRevokedException()
        if (!pushStarted) throw PushNotSentException()
        throw PushUnconfirmedException()
    }

    suspend fun isClean(): Boolean = ready && !dirty && engine.status.value is SyncStatus.Connected &&
        rejectedCount() == 0L && !hasUnsentChanges()

    fun close() {
        if (closed) return
        closed = true
        graph.close()
    }

    private suspend fun pullRates() {
        requireSynced(ServerRatesAdapter(engine, koin.get()).pull())
    }

    private fun requireSynced(ok: Boolean) {
        if (engine.status.value is SyncStatus.Revoked) throw AccessRevokedException()
        if (!ok) throw RefreshFailedException()
    }

    // Из базы: после отмены статус движка может отставать.
    private suspend fun rejectedCount(): Long =
        withContext(platform.dispatcher) { koin.get<MonetaDatabase>().syncQueries.countOutboxRejected().executeAsOne() }

    private suspend fun hasUnsentChanges(): Boolean = withContext(platform.dispatcher) { engine.hasUnsentChanges() }
}
