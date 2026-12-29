package app.moneta.sync.client.engine

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.database.SyncQueries
import app.moneta.sync.client.codec.Codecs
import app.moneta.sync.client.codec.EntityCodec
import app.moneta.sync.client.codec.Fields
import app.moneta.sync.client.codec.LocalRecord
import app.moneta.sync.client.codec.RowMeta
import app.moneta.sync.client.store.FieldMap
import app.moneta.sync.client.store.OutboxEntry
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.HlcClock
import app.moneta.sync.protocol.entity.EntitySchemas
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.RecordMerge
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlin.coroutines.cancellation.CancellationException

/** A record of the inbox that could not be written locally (UNIQUE/FK/broken value): skipped, the sync goes on. */
internal data class SkippedRecord(val type: EntityType, val id: String, val reason: String)

/** See [ServerStamps.repair]: [node] — of this device, [only] — records left from the load, `null` — the load itself. */
internal class Repair(val node: String, private val only: Set<String>?) {
    fun concerns(record: SyncRecord): Boolean = only == null || key(record.type, record.id) in only

    /** What is still to be repaired after an apply that [skipped] some records. */
    fun left(skipped: List<SkippedRecord>): Set<String> = skipped.map { key(it.type, it.id) }.filter { only == null || it in only }.toSet()

    private fun key(type: EntityType, id: String) = "$type|$id"
}

/** Outcome of [Replica.applyInbox]: records that could not be written, and how many actually changed a local row. */
internal data class InboxResult(val skipped: List<SkippedRecord>, val changed: Int)

/**
 * The local replica: capture of local edits into the outbox, application of pulled records, building and
 * acknowledging pushes. Every method runs inside the caller's database transaction.
 */
internal class Replica(
    private val q: SyncQueries,
    private val driver: SqlDriver,
    private val store: SyncStore,
    private val hlc: Stamps,
    private val appliedRevision: Int,
    private val newId: () -> String,
) {
    private val serverStamps = ServerStamps(store)
    private val payeeKeys = PayeeKeys(q, store) { id, fields ->
        complete(Codecs.of(EntityType.PAYEE), EntityType.PAYEE, id, fields, Codecs.of(EntityType.PAYEE).read(q, id))
    }

    /**
     * Turns unsynced `change_log` entries into stamped outbox fields: fields that differ from what the server is
     * known to have (shadow, overlaid with the outbox) get a stamp at the time of the change. Processed log rows are deleted.
     */
    fun capture() {
        // Downloaded rates come by the thousand, and marking them one by one is quadratic in the log size. The check comes
        // first because even an empty UPDATE notifies `change_log` listeners.
        if (q.hasUnsyncedDownloadedRates().executeAsOne()) q.markDownloadedRatesSynced()
        val changes = q.selectUnsyncedChanges().executeAsList()
        for (change in changes) {
            val codec = Codecs.ofName(change.entity_type)
            if (codec == null) {
                q.markEntityChangesSynced(change.entity_type, change.entity_id, change.seq)
                continue
            }
            try {
                val id = codec.protocolId(q, change.entity_id)
                val local = id?.let { codec.read(q, it) }
                if (local != null) stampDiff(local, change.changed_at)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The entry stays unsynced and is retried; the rest of the queue goes on.
                continue
            }
            q.markEntityChangesSynced(change.entity_type, change.entity_id, change.seq)
        }
        // Only when there is something to delete: the statement notifies `change_log` listeners even when it deletes nothing.
        if (q.hasSyncedChanges().executeAsOne()) q.deleteSyncedChanges()
    }

    private fun stampDiff(local: LocalRecord, changedAt: Long) {
        val known = store.shadow(local.type, local.id).orEmpty()
        val out = store.outbox(local.type, local.id)
        val effective = known.mapValues { it.value.v } + out?.fields.orEmpty().mapValues { it.value.v }
        val changed = local.fields.filter { (name, value) ->
            effective[name] != value && !FieldRevisions.isPending(local.type, name, appliedRevision)
        }
        if (changed.isEmpty()) return
        // The clock may have been moved back after the edits it stamped too far ahead.
        val t = hlc.stampAt(changedAt).above((known.values + out?.fields.orEmpty().values).maxOfOrNull { it.t })
        store.setOutbox(local.type, local.id, out?.fields.orEmpty() + changed.mapValues { FieldValue(it.value, t) })
    }

    /**
     * After a re-pull that lifts the applied revision from [fromRevision]: local values of the fields that were pending
     * and differ from what the server is known to have (edits made in the window) are stamped now, so they reach the family.
     */
    fun restagePending(fromRevision: Int) {
        for (codec in Codecs.all) {
            if (!FieldRevisions.hasFields(codec.type)) continue
            for (record in codec.readAll(q)) {
                val names = record.fields.keys.filter { FieldRevisions.isPending(record.type, it, fromRevision) }
                if (names.isEmpty()) continue
                val known = store.shadow(record.type, record.id).orEmpty()
                val out = store.outbox(record.type, record.id)
                val effective = known.mapValues { it.value.v } + out?.fields.orEmpty().mapValues { it.value.v }
                val changed = names.filter { name ->
                    val value = record.fields.getValue(name)
                    val seen = effective[name]
                    if (seen == null) value !is JsonNull && value != codec.defaults[name] else seen != value
                }
                if (changed.isEmpty()) continue
                val t = hlc.now()
                store.setOutbox(record.type, record.id, out?.fields.orEmpty() + changed.associateWith { FieldValue(record.fields.getValue(it), t) })
            }
        }
    }

    /** First upload (S6): every synced row with all its fields, stamped `(updated_at, 0, device)`. */
    fun stageEverything(node: String) {
        store.clearAll()
        for (codec in Codecs.all) {
            for (record in codec.readAll(q)) {
                val t = Hlc(record.updatedAt.coerceIn(0, MAX_WALL), 0, node)
                hlc.receive(t)
                store.setOutbox(record.type, record.id, record.fields.mapValues { FieldValue(it.value, t) })
            }
        }
        q.maxChangeSeq().executeAsOne().MAX?.let(q::markChangesSyncedUpTo)
    }

    /** Applies the inbox in dependency order; records that cannot be written stay there and are retried next time. */
    fun applyInbox(fallbackAuthor: String, now: Long, repair: Repair? = null): InboxResult {
        capture()
        val order = Codecs.all.withIndex().associate { it.value.type to it.index }
        val records = store.inbox().sortedWith(
            compareBy<SyncRecord> { order.getValue(it.type) }
                .thenBy { it.type == EntityType.CATEGORY && (it.fields["parentId"]?.v ?: NULL) !is JsonNull }
                .thenBy { it.revision },
        )
        val released = payeeKeys.settle(records)
        val skipped = mutableListOf<SkippedRecord>()
        var changed = 0
        for (record in records) {
            driver.execute(null, "SAVEPOINT sync_record", 0)
            try {
                if (repair?.concerns(record) == true) serverStamps.repair(record, repair.node)
                if (apply(record, fallbackAuthor, now, record.type == EntityType.PAYEE && record.id in released)) changed++
                driver.execute(null, "RELEASE sync_record", 0)
                record.revision?.let(store::removeInbox)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The comment keeps Android before API 28 from taking a statement starting with "ROL" for a rollback
                // of the whole transaction.
                driver.execute(null, "/* savepoint */ ROLLBACK TO sync_record", 0)
                driver.execute(null, "RELEASE sync_record", 0)
                skipped += SkippedRecord(record.type, record.id, e.message ?: e::class.simpleName.orEmpty())
            }
        }
        return InboxResult(skipped, changed)
    }

    /** Returns whether the local row was written; [touched] — its row was already changed for this record. */
    private fun apply(server: SyncRecord, fallbackAuthor: String, now: Long, touched: Boolean): Boolean {
        server.fields.values.forEach { hlc.receive(it.t) }
        val codec = Codecs.of(server.type)
        val schema = EntitySchemas.of(server.type)
        val local = codec.read(q, server.id)
        val out = store.outbox(server.type, server.id)
        val pending = out?.let { complete(codec, server.type, server.id, it.fields, local) }
        val merged = if (pending == null) {
            server.fields
        } else {
            RecordMerge.merge(server, SyncRecord(server.type, server.id, pending), schema).record.fields
        }
        val values = codec.defaults + local?.fields.orEmpty() + merged.mapValues { it.value.v }
        val written = touched || local == null || local.fields != values.filterKeys { it in local.fields }
        if (written) {
            val meta = RowMeta(
                createdAt = server.createdAt ?: local?.createdAt ?: now,
                updatedAt = merged.values.maxOfOrNull { it.t.wallMillis } ?: now,
                // The row mapper parses the author as a UUID: a malformed one would break reading the table.
                authorId = server.authorId?.takeIf { kotlin.uuid.Uuid.parseOrNull(it) != null } ?: local?.authorId ?: fallbackAuthor,
            )
            codec.write(q, server.id, Fields(values), meta, newId)
        }
        store.setShadow(server.type, server.id, server.fields)
        if (out != null && pending != null) {
            // From the completed fields: a group that won keeps its untouched fields with their old stamps, otherwise
            // the next push would complete it from the new shadow, i.e. with the server's values.
            val keep = pending.filter { (name, value) -> merged[name] == value && server.fields[name] != value }
            store.setOutbox(server.type, server.id, keep, rejected = out.rejected && keep.isNotEmpty())
        }
        return written
    }

    /**
     * Pending records to push, with whole groups (protocol §5): missing group fields keep their known stamp. [serverTime] —
     * of the last pull, `null` before the first one.
     */
    fun pushBatch(serverTime: Long?): List<SyncRecord> {
        val pending = store.pendingOutbox().map { if (serverTime == null) it else serverStamps.align(it, serverTime) }
        // Rejected records are not sent, but are still compared with what the family sends.
        if (serverTime != null && q.countOutboxRejected().executeAsOne() > 0) {
            for (codec in Codecs.all) store.outboxes(codec.type).filter { it.rejected }.forEach { serverStamps.align(it, serverTime) }
        }
        return payeeKeys.sendable(pending, serverTimeKnown = serverTime != null).mapNotNull(::toPush)
    }

    private fun toPush(out: OutboxEntry): SyncRecord? {
        val codec = Codecs.of(out.type)
        val local = codec.read(q, out.id)
        val shadow = store.shadow(out.type, out.id)
        return SyncRecord(
            type = out.type,
            id = out.id,
            fields = complete(codec, out.type, out.id, out.fields, local),
            createdAt = local?.createdAt,
            authorId = local?.authorId,
        ).takeIf { shadow != null || local != null }
    }

    /** Whether a push now would carry an import key given up in favour of a claim the last pull confirmed. */
    fun hasKeysToGiveUp(): Boolean = payeeKeys.hasSendable()

    /** Server acknowledged [sent]: what was sent is now the known server state, unless edited meanwhile. */
    fun acknowledge(sent: List<SyncRecord>, rejected: Set<Pair<EntityType, String>>) {
        for (record in sent) {
            val out = store.outbox(record.type, record.id) ?: continue
            if (record.type to record.id in rejected) {
                store.setOutbox(record.type, record.id, out.fields, rejected = true)
                continue
            }
            store.setShadow(record.type, record.id, store.shadow(record.type, record.id).orEmpty() + record.fields)
            store.setOutbox(record.type, record.id, out.fields.filter { (name, value) -> record.fields[name] != value })
        }
    }

    private fun complete(codec: EntityCodec, type: EntityType, id: String, fields: FieldMap, local: LocalRecord?): FieldMap {
        val schema = EntitySchemas.of(type)
        val groups = schema.atomicGroups + listOfNotNull(schema.shapeGroup)
        val touched = groups.filter { group -> group.any { it in fields } }
        if (touched.isEmpty()) return fields
        val shadow = store.shadow(type, id).orEmpty()
        val maxT = fields.values.maxOf { it.t }
        val result = fields.toMutableMap()
        for (name in touched.flatten()) {
            if (name in result || FieldRevisions.isPending(type, name, appliedRevision)) continue
            result[name] = shadow[name] ?: FieldValue(local?.fields?.get(name) ?: codec.defaults[name] ?: NULL, maxT)
        }
        return result
    }

    private companion object {
        const val MAX_WALL = 9_999_999_999_999L
        val NULL: JsonElement = JsonNull
    }
}

/** HLC of the device: stamps local edits close to their time, always above every stamp seen. */
internal class Stamps(node: String, private val wallClock: () -> Long) {
    private var wall: Long? = null
    private val clock = HlcClock(node) { wall ?: wallClock() }
    var last: Hlc? = null
        private set

    fun stampAt(millis: Long): Hlc {
        wall = millis
        return try {
            clock.now().also(::seen)
        } finally {
            wall = null
        }
    }

    fun now(): Hlc = clock.now().also(::seen)

    fun receive(remote: Hlc) {
        clock.receive(remote)
        seen(remote)
    }

    private fun seen(t: Hlc) {
        if (last.let { it == null || t > it }) last = t
    }
}
