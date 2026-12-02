package app.moneta.sync.client.codec

import app.moneta.core.database.SyncQueries
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/** Local state of a record in protocol terms: [id] is the protocol id (a natural key for keyed types). */
internal data class LocalRecord(
    val type: EntityType,
    val id: String,
    val fields: Map<String, JsonElement>,
    val createdAt: Long,
    val updatedAt: Long,
    val authorId: String,
)

/** Meta of a row written from sync. */
internal data class RowMeta(val createdAt: Long, val updatedAt: Long, val authorId: String)

/**
 * Row ↔ protocol fields of one entity type. [read] and [write] address a record by its protocol id;
 * keyed types (allocation, goal, rate, occurrence) find their row by the key, alive row first.
 */
internal abstract class EntityCodec(val type: EntityType) {
    /** Protocol id for a `change_log` entity id; `null` — the row is not synced (official rate, device setting). */
    abstract fun protocolId(q: SyncQueries, localId: String): String?

    abstract fun read(q: SyncQueries, id: String): LocalRecord?

    abstract fun readAll(q: SyncQueries): List<LocalRecord>

    /** Writes the record; [fields] holds every field of the type. */
    abstract fun write(q: SyncQueries, id: String, fields: Fields, meta: RowMeta, newId: () -> String)

    /** Values of fields absent both locally and in the incoming record. */
    open val defaults: Map<String, JsonElement> = emptyMap()

    protected fun record(id: String, createdAt: Long, updatedAt: Long, authorId: String, vararg fields: Pair<String, JsonElement>) =
        LocalRecord(type, id, mapOf(*fields), createdAt, updatedAt, authorId)
}

internal fun deleted(value: Long?): Pair<String, JsonElement> = "deletedAt" to V.long(value)

internal val noValue: JsonElement = JsonNull
