package app.moneta.connector.replica

import app.moneta.connector.ConnectorAccessRevokedException
import app.moneta.connector.ConnectorBackend
import app.moneta.connector.ConnectorPrincipal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val log = LoggerFactory.getLogger("app.moneta.connector")

/**
 * Реплики участников: не больше [max] в памяти, простоявшие [idle] выгружаются. Вызовы одного principal идут по
 * очереди, разные не ждут друг друга, пока занятых реплик меньше [max]. Первая загрузка данных — по одной на всех: в
 * это время нужно в разы больше памяти, чем потом, и четыре сразу не помещаются в кучу малого VPS. Загрузка дольше
 * [loadTimeout] прерывается, чтобы зависшая не держала очередь весь срок чужих вызовов.
 */
internal class Replicas(
    private val backend: ConnectorBackend,
    private val clock: Clock,
    private val max: Int = 4,
    private val idle: Duration = 10.minutes,
    private val loadTimeout: Duration = 60.seconds,
) {
    /** Не удаляется из карты: слот мал, и их не больше числа подключений. Поля меняются под [pool]. */
    private class Slot {
        val calls = Mutex()
        var replica: Replica? = null
        var busy = false
        var usedAt: Instant = Instant.DISTANT_PAST
    }

    private val slots = HashMap<ConnectorPrincipal, Slot>()
    private val pool = Mutex()
    private val permits = Semaphore(max)
    private val loading = Semaphore(1)
    private var closed = false

    suspend fun <T> use(principal: ConnectorPrincipal, block: suspend (Replica) -> T): T {
        val slot = pool.withLock {
            check(!closed) { "Replicas are closed" }
            slots.getOrPut(principal) { Slot() }
        }
        // Сначала очередь своего principal, потом разрешение: один участник не занимает больше одного.
        return slot.calls.withLock { permits.withPermit { borrow(principal, slot, block) } }
    }

    private suspend fun <T> borrow(principal: ConnectorPrincipal, slot: Slot, block: suspend (Replica) -> T): T {
        val evicted = mutableListOf<Replica>()
        pool.withLock {
            check(!closed) { "Replicas are closed" }
            slot.busy = true
            if (slot.replica == null) {
                while (slots.values.count { it.replica != null || it.busy } > max) {
                    val victim = slots.values.filter { !it.busy && it.replica != null }.minByOrNull { it.usedAt } ?: break
                    victim.replica?.let(evicted::add)
                    victim.replica = null
                }
            }
        }
        try {
            // Вне замка пула: чужой холодный старт никого не держит.
            evicted.forEach(::discard)
            val replica = slot.replica ?: create(principal, slot)
            return block(replica)
        } finally {
            withContext(NonCancellable) { giveBack(slot) }
        }
    }

    // NonCancellable: отменённый вызов не должен потерять уже созданную базу.
    private suspend fun create(principal: ConnectorPrincipal, slot: Slot): Replica = withContext(NonCancellable + Dispatchers.IO) {
        val replica = Replica(principal, backend, clock, loading, loadTimeout)
        pool.withLock { slot.replica = replica }
        replica
    }

    private suspend fun giveBack(slot: Slot) {
        val replica = slot.replica
        val clean = replica != null && runCatching { replica.isClean() }.getOrDefault(false)
        val dropped = pool.withLock {
            slot.busy = false
            slot.usedAt = clock.now()
            if (clean && !closed) null else replica.also { slot.replica = null }
        }
        dropped?.let(::discard)
    }

    suspend fun evictIdle() {
        val evicted = pool.withLock {
            val now = clock.now()
            take { now - it.usedAt >= idle }
        }
        evicted.forEach(::discard)
    }

    /**
     * Проверяет устройства свободных реплик и [others] (каждое один раз), выгружает реплики отозванных и возвращает
     * id этих устройств: `/mcp` их уже не примет, а данные семьи лежали бы в памяти. Проверка идёт вне замка пула;
     * её сбой (не отзыв) ничего не выгружает.
     */
    suspend fun evictRevoked(others: List<ConnectorPrincipal> = emptyList()): Set<UUID> {
        val free = pool.withLock {
            slots.filterValues { !it.busy && it.replica != null }.keys.toList()
        }
        val revoked = (free + others).distinctBy { it.deviceId }.filter { isRevoked(it) }.map { it.deviceId }.toSet()
        // Пока проверяли, реплику могли занять: занятые не трогаются.
        val dropped = pool.withLock {
            slots.filterKeys { it.deviceId in revoked }.values.filter { !it.busy }.mapNotNull { slot ->
                slot.replica.also { slot.replica = null }
            }
        }
        dropped.forEach(::discard)
        return revoked
    }

    // family — самый дешёвый вызов, которым бэкенд проверяет устройство.
    private suspend fun isRevoked(principal: ConnectorPrincipal): Boolean = try {
        backend.family(principal)
        false
    } catch (e: CancellationException) {
        throw e
    } catch (_: ConnectorAccessRevokedException) {
        true
    } catch (e: Exception) {
        log.warn("Revocation check failed: {}", e.javaClass.name)
        false
    }

    /** Свободные реплики закрываются сразу, занятые — когда вернутся. */
    suspend fun close() {
        val evicted = pool.withLock {
            closed = true
            take { true }
        }
        evicted.forEach(::discard)
    }

    /** Под [pool]: забирает реплики незанятых слотов, подходящих под [filter]. */
    private fun take(filter: (Slot) -> Boolean): List<Replica> = slots.values.filter { !it.busy && filter(it) }.mapNotNull { slot ->
        slot.replica.also { slot.replica = null }
    }

    private fun discard(replica: Replica) {
        try {
            replica.close()
        } catch (e: Exception) {
            log.warn("Replica close failed: {}", e.javaClass.name)
        }
    }
}
