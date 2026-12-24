package app.moneta.connector

import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.MemberDto
import app.moneta.sync.protocol.api.OfficialRateDto
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.RatesResponse
import app.moneta.sync.protocol.api.RejectReason
import app.moneta.sync.protocol.api.Rejection
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.entity.EntitySchemas
import app.moneta.sync.protocol.entity.validate
import app.moneta.sync.protocol.entity.validateNew
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.RecordMerge
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Clock

/** Сервер синка в памяти: по семье на хранилище, слияние тем же `RecordMerge`. Умеет падать, отклонять, зависать и отзывать. */
class FakeBackend(private val clock: Clock) : ConnectorBackend {

    private class Family {
        val records = LinkedHashMap<Pair<EntityType, String>, SyncRecord>()
        var revision = 0L
    }

    private val families = ConcurrentHashMap<UUID, Family>()

    /** Кто прислал каждую принятую запись. */
    val pushedBy = ConcurrentHashMap<String, ConnectorPrincipal>()
    val rates = ConcurrentHashMap<UUID, List<OfficialRateDto>>()
    val revoked: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    @Volatile var reject: (SyncRecord) -> RejectReason? = { null }

    @Volatile var failPush = false

    /** Выполняется, когда записи уже сохранены, а ответ ещё не ушёл: потерять ответ, сломать или подвесить следующий `pull`. */
    @Volatile var afterPush: (ConnectorPrincipal) -> Unit = {}

    @Volatile var failPull = false
    @Volatile var pullError: Exception? = null

    @Volatile var failFamily = false

    /** Пока не завершено, `pull` этого устройства висит. */
    val hangPull = ConcurrentHashMap<UUID, CompletableDeferred<Unit>>()

    /** Сигнал, что зависающий `pull` начался. */
    val pullStarted = CompletableDeferred<Unit>()

    /** То же, но для каждого зависания: [pullStarted] срабатывает один раз. */
    @Volatile var onHang: () -> Unit = {}

    private val running = ConcurrentHashMap<UUID, AtomicInteger>()

    /** Наибольшее число одновременных `pull` одного устройства. */
    val maxParallelPulls = AtomicInteger()

    private val runningPulls = AtomicInteger()

    /** То же по всем устройствам вместе. */
    val maxParallelPullsOfAll = AtomicInteger()

    /** Задержка каждого `pull`, чтобы параллельные вызовы успевали пересечься. */
    @Volatile var pullDelayMillis = 0L

    fun records(familyId: UUID, type: EntityType): List<SyncRecord> = family(familyId).let { family ->
        synchronized(family) { family.records.values.filter { it.type == type } }
    }

    fun remove(familyId: UUID, type: EntityType) {
        val family = family(familyId)
        synchronized(family) { family.records.keys.removeIf { it.first == type } }
    }

    override suspend fun pull(principal: ConnectorPrincipal, after: Long, limit: Int): PullResponse {
        check(principal)
        val counter = running.getOrPut(principal.deviceId) { AtomicInteger() }
        maxParallelPulls.accumulateAndGet(counter.incrementAndGet(), ::maxOf)
        maxParallelPullsOfAll.accumulateAndGet(runningPulls.incrementAndGet(), ::maxOf)
        try {
            hangPull[principal.deviceId]?.let {
                pullStarted.complete(Unit)
                onHang()
                it.await()
            }
            if (pullDelayMillis > 0) delay(pullDelayMillis)
            if (failPull) error("pull failed")
            pullError?.let { throw it }
            val family = family(principal.familyId)
            return synchronized(family) {
                val rows = family.records.values.filter { it.revision!! > after }.sortedBy { it.revision }
                val page = rows.take(limit)
                PullResponse(page, page.lastOrNull()?.revision ?: after, rows.size > limit, clock.now().toEpochMilliseconds())
            }
        } finally {
            counter.decrementAndGet()
            runningPulls.decrementAndGet()
        }
    }

    override suspend fun push(principal: ConnectorPrincipal, records: List<SyncRecord>): PushResponse {
        check(principal)
        if (failPush) error("push failed")
        val family = family(principal.familyId)
        val response = synchronized(family) {
            var accepted = 0
            val rejected = mutableListOf<Rejection>()
            for (record in records) {
                val reason = reject(record)
                if (reason != null) {
                    rejected += Rejection(record.type, record.id, reason, "detail")
                    continue
                }
                val key = record.type to record.id
                // Те же проверки, что в SyncService.
                val schema = EntitySchemas.of(record.type)
                val stored = family.records[key]
                val invalid = schema.validate(record)
                if (invalid != null) {
                    rejected += Rejection(record.type, record.id, invalid.reason, invalid.detail)
                    continue
                }
                if (stored == null && (record.createdAt == null || record.authorId == null)) {
                    rejected += Rejection(record.type, record.id, RejectReason.MISSING_META, "createdAt and authorId are required")
                    continue
                }
                val invalidNew = if (stored == null) schema.validateNew(record.fields) else null
                if (invalidNew != null) {
                    rejected += Rejection(record.type, record.id, invalidNew.reason, invalidNew.detail)
                    continue
                }
                val result = RecordMerge.merge(stored, record, schema)
                if (result.changedFields.isNotEmpty()) {
                    family.records[key] = result.record.copy(revision = ++family.revision)
                    pushedBy[record.id] = principal
                    accepted++
                }
            }
            PushResponse(accepted, records.size - accepted - rejected.size, 0, rejected, family.revision, clock.now().toEpochMilliseconds())
        }
        afterPush(principal)
        return response
    }

    override suspend fun rates(principal: ConnectorPrincipal, after: Long, limit: Int): RatesResponse {
        check(principal)
        val all = rates[principal.familyId].orEmpty()
        return RatesResponse(all.drop(after.toInt()), emptyList(), all.size.toLong(), false)
    }

    override suspend fun family(principal: ConnectorPrincipal): FamilyResponse {
        check(principal)
        if (failFamily) error("family failed")
        val member = MemberDto(principal.memberId.toString(), "Участник", Role.MEMBER, 0)
        return FamilyResponse(principal.familyId.toString(), "Семья", listOf(member), emptyList(), principal.deviceId.toString())
    }

    private fun family(id: UUID): Family = families.getOrPut(id) { Family() }

    private fun check(principal: ConnectorPrincipal) {
        if (principal.deviceId in revoked) throw ConnectorAccessRevokedException()
    }
}
