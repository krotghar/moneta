package app.moneta.sync.client.engine

import app.moneta.sync.client.store.FieldMap
import app.moneta.sync.client.store.OutboxEntry
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.api.SyncLimits
import app.moneta.sync.protocol.entity.EntitySchema
import app.moneta.sync.protocol.entity.EntitySchemas
import app.moneta.sync.protocol.entity.validate
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.SyncRecord

/**
 * The server pulls stamps far ahead of its clock back to its own time and does not say so. The device would go on
 * comparing with a stamp the family does not have, so such stamps are brought to the time of the server here, before they
 * are sent, and stay so in the outbox. Call inside a transaction.
 */
internal class ServerStamps(private val store: SyncStore) {

    fun align(out: OutboxEntry, serverTime: Long): OutboxEntry {
        if (out.fields.values.none { it.t.isAheadOf(serverTime) }) return out
        val schema = EntitySchemas.of(out.type)
        val shadow = store.shadow(out.type, out.id).orEmpty()
        val aligned = out.fields.mapValues { (name, field) ->
            if (field.t.isAheadOf(serverTime)) {
                field.copy(t = field.t.copy(wallMillis = serverTime).above(shadow.latestStamp(schema.mergedWith(name))))
            } else {
                field
            }
        }
        store.setOutbox(out.type, out.id, aligned, out.rejected)
        return out.copy(fields = aligned)
    }

    /**
     * Once after an update, before the record of the full load is applied. A version without [align] took the server to have
     * edits it had silently refused: the shadow is later than the server. The shadow is corrected, and such an edit is queued
     * again if the server has an earlier edit of this device ([node]) in its place. It is stamped right after that one: any
     * other edit made since wins. Import keys are not entered by hand, and a key may have moved to another record since.
     */
    fun repair(server: SyncRecord, node: String) {
        val shadow = store.shadow(server.type, server.id).orEmpty()
        val out = store.outbox(server.type, server.id)
        if (out == null && shadow.none { (name, known) -> server.fields[name].let { it != null && it.t < known.t } }) return
        val schema = EntitySchemas.of(server.type)
        val waiting = completeGroups(out?.fields.orEmpty(), shadow, schema)
        val requeued = fitting(refused(shadow, server.fields, schema, node) - waiting.keys, waiting, server, schema)
        if (shadow.isNotEmpty()) store.setShadow(server.type, server.id, shadow.mapValues { (name, known) -> server.fields[name]?.takeIf { it.t < known.t } ?: known })
        val queue = requeued + distinct(waiting, server.fields)
        if (queue != out?.fields.orEmpty()) store.setOutbox(server.type, server.id, queue, rejected = out?.rejected == true && requeued.isEmpty())
    }

    /** With the values this device had: after the correction the rest of a group would come from an edit of somebody else. */
    private fun completeGroups(waiting: FieldMap, shadow: FieldMap, schema: EntitySchema): FieldMap {
        val names = schema.atomicGroups.filter { group -> group != KEY && group.any { it in waiting } }.flatten()
        return shadow.filterKeys { it in names } + waiting
    }

    /**
     * The server answers a repeated edit with the stamp it once gave it, even when the edit loses by that stamp, and does not
     * say so. Moved by a millisecond, the edit is a new one and is compared as it is here. [PayeeKeys] knows its own edits by
     * the stamp.
     */
    private fun distinct(waiting: FieldMap, server: FieldMap): FieldMap {
        if (waiting.all { (name, field) -> server[name]?.v == field.v }) return waiting
        return waiting.mapValues { (name, field) -> if (name in KEY) field else field.copy(t = field.t.copy(wallMillis = field.t.wallMillis + 1)) }
    }

    private fun refused(shadow: FieldMap, server: FieldMap, schema: EntitySchema, node: String): FieldMap {
        val groups = schema.atomicGroups
        val units = groups + (schema.fieldNames - groups.flatten().toSet()).map(::setOf)
        return units.filter { it != KEY }.flatMap { unit ->
            val own = shadow.latestStamp(unit) ?: return@flatMap emptyList()
            val kept = server.latestStamp(unit) ?: return@flatMap emptyList()
            if (own <= kept || own.node != node || kept.node != node) return@flatMap emptyList()
            val t = kept.copy(wallMillis = kept.wallMillis + 1)
            unit.filter { name -> shadow[name].let { it != null && server[name]?.v != it.v } }.map { it to FieldValue(shadow.getValue(it).v, t) }
        }.toMap()
    }

    /** [refused], without the form of an operation, or nothing: whatever still makes a valid record with the fields of the server. */
    private fun fitting(refused: FieldMap, waiting: FieldMap, server: SyncRecord, schema: EntitySchema): FieldMap {
        val known = server.fields.filterKeys { it in schema.fieldNames }
        return listOf(refused, refused - schema.shapeGroup.orEmpty()).firstOrNull { fields ->
            listOf(known + fields, known + fields + waiting).all { schema.validate(server.id, it) == null }
        }.orEmpty()
    }

    private companion object {
        val KEY = setOf("externalSource", "externalId")
    }
}

internal fun Hlc.isAheadOf(serverTime: Long): Boolean = wallMillis > serverTime + SyncLimits.CLOCK_SKEW_CLAMP_MILLIS

/** This stamp, or one right after [known] when it would lose to it. */
internal fun Hlc.above(known: Hlc?): Hlc = if (known != null && this <= known) copy(wallMillis = known.wallMillis + 1) else this

internal fun FieldMap.latestStamp(names: Set<String>): Hlc? = names.mapNotNull { this[it]?.t }.maxOrNull()

/** [name] and the fields whose stamps may decide its fate in a merge. */
internal fun EntitySchema.mergedWith(name: String): Set<String> =
    (atomicGroups + listOfNotNull(shapeGroup)).filter { name in it }.flatten().toSet() + name
