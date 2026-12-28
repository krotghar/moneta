package app.moneta.sync.client.engine

import app.moneta.sync.client.store.FieldMap
import app.moneta.sync.client.store.OutboxEntry
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.api.SyncLimits
import app.moneta.sync.protocol.entity.EntitySchema
import app.moneta.sync.protocol.entity.EntitySchemas
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue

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
     * What a version without [align] left: the device takes the server to have its last edit, but the server refused it for
     * an earlier edit of the same device. Queues that edit again and corrects the shadow; an edit of any other device on the
     * server stays. [node] — of this device, [serverTime] — of the load [server] came with.
     */
    fun requeueRefused(server: FieldMap, type: EntityType, id: String, node: String, serverTime: Long) {
        val shadow = store.shadow(type, id) ?: return
        val stale = shadow.filter { (name, known) -> server[name].let { it != null && it.t < known.t } }
        if (stale.isEmpty()) return
        val refused = EntitySchemas.of(type).units()
            // Import keys are not entered by hand, and a key may have moved to another record since.
            .filter { "externalId" !in it.names && it.isRefused(shadow, server, node) }
            .flatMap { unit ->
                val t = Hlc(serverTime, 0, node).above(server.latestStamp(unit.names))
                unit.names.mapNotNull { name -> shadow[name]?.let { name to FieldValue(it.v, t) } }
            }.toMap()
        store.setShadow(type, id, shadow + stale.keys.associateWith { server.getValue(it) })
        if (refused.isEmpty()) return
        store.setOutbox(type, id, refused + store.outbox(type, id)?.fields.orEmpty())
    }

    /** Fields that win or lose together; [whole] — by the latest stamp of the group, otherwise by the stamp of each field. */
    private class MergeUnit(val names: Set<String>, val whole: Boolean) {
        fun isRefused(shadow: FieldMap, server: FieldMap, node: String): Boolean {
            val different = names.filter { name -> server[name].let { it != null && shadow[name] != null && it.v != shadow.getValue(name).v } }
            if (different.isEmpty()) return false
            val pairs = if (whole) {
                listOf(shadow.latestStamp(names)!! to server.latestStamp(names)!!)
            } else {
                different.map { shadow.getValue(it).t to server.getValue(it).t }
            }
            return pairs.all { (own, other) -> own > other && own.node == node && other.node == node }
        }
    }

    private fun EntitySchema.units(): List<MergeUnit> {
        val shape = shapeGroup.orEmpty()
        val groups = atomicGroups.filter { group -> group.none { it in shape } }
        val single = fieldNames - shape - groups.flatten().toSet()
        return listOfNotNull(shapeGroup?.let { MergeUnit(it, whole = false) }) + groups.map { MergeUnit(it, whole = true) } +
            single.map { MergeUnit(setOf(it), whole = false) }
    }
}

internal fun Hlc.isAheadOf(serverTime: Long): Boolean = wallMillis > serverTime + SyncLimits.CLOCK_SKEW_CLAMP_MILLIS

/** This stamp, or one right after [known] when it would lose to it. */
internal fun Hlc.above(known: Hlc?): Hlc = if (known != null && this <= known) copy(wallMillis = known.wallMillis + 1) else this

internal fun FieldMap.latestStamp(names: Set<String>): Hlc? = names.mapNotNull { this[it]?.t }.maxOrNull()

/** [name] and the fields whose stamps may decide its fate in a merge. */
internal fun EntitySchema.mergedWith(name: String): Set<String> =
    (atomicGroups + listOfNotNull(shapeGroup)).filter { name in it }.flatten().toSet() + name
