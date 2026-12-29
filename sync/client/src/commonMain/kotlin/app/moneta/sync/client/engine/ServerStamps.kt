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
     * edits it had silently refused, and went on repeating the ones whose answer was lost.
     *
     * A record with something waiting keeps the edits of this device as they are. For any other one the refused edit is queued
     * again if the server has an earlier edit of this device ([node]) in its place. It is stamped right after that one, before
     * any stamp a device that has seen it can give: every other edit made since wins.
     */
    fun repair(server: SyncRecord, node: String) {
        val schema = EntitySchemas.of(server.type)
        val shadow = store.shadow(server.type, server.id).orEmpty()
        val out = store.outbox(server.type, server.id)
        if (out != null) {
            store.setOutbox(server.type, server.id, renewed(completed(out.fields, shadow, schema), server.fields), out.rejected)
            return
        }
        val requeued = fitting(refused(shadow, server.fields, schema, node), server, schema)
        if (requeued.isEmpty()) return
        // The rest of a group is completed from here.
        store.setShadow(server.type, server.id, server.fields)
        store.setOutbox(server.type, server.id, requeued)
    }

    /** With the values this device had: completed from the server, a form could be made of edits of two devices. */
    private fun completed(waiting: FieldMap, shadow: FieldMap, schema: EntitySchema): FieldMap {
        val groups = (schema.atomicGroups + listOfNotNull(schema.shapeGroup)).filter { group -> group != KEY && group.any { it in waiting } }
        return shadow.filterKeys { name -> groups.any { name in it } } + waiting
    }

    /**
     * The server answers a repeated edit with the stamp it once gave it, even when the edit loses by that stamp, and does not
     * say so. Moved by a millisecond, the edit is a new one and is compared as it is here. One that has lost already stays as
     * it is, or it would overtake the winner. [PayeeKeys] knows a key it gave up by the stamp.
     */
    private fun renewed(waiting: FieldMap, server: FieldMap): FieldMap = waiting.mapValues { (name, field) ->
        val lost = server[name].let { it != null && it.t >= field.t }
        if (lost || field.t.isGiveUp()) field else field.copy(t = field.t.copy(wallMillis = field.t.wallMillis + 1))
    }

    /** Import keys are not entered by hand, and a key may have moved to another record since. */
    private fun refused(shadow: FieldMap, server: FieldMap, schema: EntitySchema, node: String): FieldMap {
        val groups = schema.atomicGroups
        val units = groups + (schema.fieldNames - groups.flatten().toSet()).map(::setOf)
        return units.filter { it != KEY }.flatMap { unit ->
            val own = shadow.latestStamp(unit) ?: return@flatMap emptyList()
            val kept = server.latestStamp(unit) ?: return@flatMap emptyList()
            if (own <= kept || own.node != node || kept.node != node) return@flatMap emptyList()
            val t = kept.next()
            unit.filter { name -> shadow[name].let { it != null && server[name]?.v != it.v } }.map { it to FieldValue(shadow.getValue(it).v, t) }
        }.toMap()
    }

    /** [refused], without the form of an operation, or nothing: whatever still makes a valid record with the fields of the server. */
    private fun fitting(refused: FieldMap, server: SyncRecord, schema: EntitySchema): FieldMap {
        if (refused.isEmpty()) return refused
        val known = server.fields.filterKeys { it in schema.fieldNames }
        return listOf(refused, refused - schema.shapeGroup.orEmpty()).firstOrNull { schema.validate(server.id, known + it) == null }.orEmpty()
    }

    private companion object {
        val KEY = setOf("externalSource", "externalId")
    }
}

internal fun Hlc.isAheadOf(serverTime: Long): Boolean = wallMillis > serverTime + SyncLimits.CLOCK_SKEW_CLAMP_MILLIS

/** This stamp, or one right after [known] when it would lose to it. */
internal fun Hlc.above(known: Hlc?): Hlc = if (known != null && this <= known) copy(wallMillis = known.wallMillis + 1) else this

/** Right after this stamp and before any other one of the same device, whose next stamp has a bigger counter. */
internal fun Hlc.next(): Hlc = copy(node = "$node$NEXT")

private fun Hlc.isGiveUp(): Boolean = node.endsWith(NEXT)

private const val NEXT = "-0"

internal fun FieldMap.latestStamp(names: Set<String>): Hlc? = names.mapNotNull { this[it]?.t }.maxOrNull()

/** [name] and the fields whose stamps may decide its fate: the server takes a group, and a form that does not fit, as a whole. */
private fun EntitySchema.mergedWith(name: String): Set<String> =
    (atomicGroups + listOfNotNull(shapeGroup)).filter { name in it }.flatten().toSet() + name
