package app.moneta.sync.client.store

import app.moneta.core.database.SyncQueries
import app.moneta.sync.protocol.api.SyncJson
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

internal typealias FieldMap = Map<String, FieldValue>

internal data class OutboxEntry(val type: EntityType, val id: String, val fields: FieldMap, val rejected: Boolean)

private val fieldsSerializer = MapSerializer(String.serializer(), FieldValue.serializer())

/** Shadow, outbox and inbox of `core:database` (schema 5) in protocol types. Call inside a transaction. */
internal class SyncStore(private val q: SyncQueries) {

    fun shadow(type: EntityType, id: String): FieldMap? =
        q.selectShadow(type.name, id).executeAsOneOrNull()?.let(::decode)

    fun shadows(type: EntityType): Map<String, FieldMap> =
        q.selectShadows(type.name).executeAsList().associate { it.record_id to decode(it.fields) }

    fun setShadow(type: EntityType, id: String, fields: FieldMap) {
        q.deleteShadow(type.name, id)
        q.insertShadow(type.name, id, encode(fields))
    }

    fun outbox(type: EntityType, id: String): OutboxEntry? =
        q.selectOutbox(type.name, id).executeAsOneOrNull()?.let { OutboxEntry(type, id, decode(it.fields), it.rejected != 0L) }

    fun outboxes(type: EntityType): List<OutboxEntry> =
        q.selectOutboxOfType(type.name).executeAsList().map { OutboxEntry(type, it.record_id, decode(it.fields), it.rejected != 0L) }

    fun pendingOutbox(): List<OutboxEntry> = q.selectOutboxPending().executeAsList().mapNotNull { row ->
        EntityType.entries.firstOrNull { it.name == row.entity_type }?.let { OutboxEntry(it, row.record_id, decode(row.fields), false) }
    }

    fun setOutbox(type: EntityType, id: String, fields: FieldMap, rejected: Boolean = false) {
        q.deleteOutbox(type.name, id)
        if (fields.isNotEmpty()) q.insertOutbox(type.name, id, encode(fields), if (rejected) 1L else 0L)
    }

    fun addInbox(records: List<SyncRecord>) {
        for (record in records) {
            val revision = record.revision ?: continue
            q.deleteInboxRecord(record.type.name, record.id)
            q.insertInbox(revision, record.type.name, record.id, SyncJson.encodeToString(SyncRecord.serializer(), record))
        }
    }

    fun removeInbox(revision: Long) = q.deleteInboxRevision(revision)

    fun inbox(): List<SyncRecord> = q.selectInbox().executeAsList().map { SyncJson.decodeFromString(SyncRecord.serializer(), it.record) }

    fun clearAll() {
        q.clearInbox()
        q.clearOutbox()
        q.clearShadow()
    }

    private fun encode(fields: FieldMap): String = SyncJson.encodeToString(fieldsSerializer, fields)

    private fun decode(text: String): FieldMap = SyncJson.decodeFromString(fieldsSerializer, text)
}
