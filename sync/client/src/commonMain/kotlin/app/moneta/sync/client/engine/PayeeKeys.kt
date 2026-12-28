package app.moneta.sync.client.engine

import app.moneta.core.database.SyncQueries
import app.moneta.sync.client.store.FieldMap
import app.moneta.sync.client.store.OutboxEntry
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.api.SyncLimits
import app.moneta.sync.protocol.entity.EntitySchemas
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.RecordMerge
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * One holder for an import key that merges on different devices gave to several payees: the key is unique in the local
 * database, so the second payee, and its operations after it, could not be written.
 *
 * The holder is the payee that got the key last by the stamps of the family. The others give it up by an edit whose
 * stamp is derived from their own claim, not from the clock: every device makes the same edit, and it never wins over a
 * later claim. Call inside a transaction.
 */
internal class PayeeKeys(
    private val q: SyncQueries,
    private val store: SyncStore,
    private val complete: (id: String, fields: FieldMap) -> FieldMap,
) {
    private data class Key(val source: JsonElement, val id: JsonElement)

    private class Claim(val payeeId: String, val key: Key, val stamp: Hlc) : Comparable<Claim> {
        override fun compareTo(other: Claim): Int = compareValuesBy(this, other, { it.stamp }, { it.payeeId })
    }

    /** Settles the keys touched by [inbox] before it is applied; returns the payees whose rows lost a key here. */
    fun settle(inbox: List<SyncRecord>): Set<String> {
        val incoming = inbox.filter { it.type == EntityType.PAYEE }.associate { it.id to it.fields }
        if (incoming.isEmpty()) return emptySet()
        val shadows = store.shadows(EntityType.PAYEE)
        val outboxes = store.outboxes(EntityType.PAYEE).associateBy { it.id }
        val touched = incoming.flatMap { (id, fields) -> listOf(fields, shadows[id], outboxes[id]?.fields) }.mapNotNullTo(mutableSetOf()) { it?.key() }
        if (touched.isEmpty()) return emptySet()

        val claims = (shadows.keys + outboxes.keys + incoming.keys)
            .mapNotNull { id -> claim(id, incoming[id] ?: shadows[id], outboxes[id]) }
            .filter { it.key in touched }
            .groupBy { it.key }
        val released = mutableSetOf<String>()
        for (key in touched) {
            val holder = claims[key]?.max()
            claims[key].orEmpty().filter { it !== holder }.forEach { giveUp(it, outboxes[it.payeeId]) }
            val row = q.payeeByKey(key.source.jsonPrimitive.content, key.id.jsonPrimitive.content).executeAsOneOrNull()
            if (row != null && row != holder?.payeeId) {
                q.setPayeeKey(null, null, row)
                released += row
            }
            if (holder != null) keep(holder, outboxes[holder.payeeId], incoming[holder.payeeId] ?: shadows[holder.payeeId], arrives = holder.payeeId in incoming)
        }
        return released
    }

    /**
     * Brings the queued stamps of keys that the server would pull back to its own time there already, and keeps them so. A
     * claim whose answer was lost is otherwise compared here with a stamp the family does not have, and another payee
     * gives the key up to it.
     */
    fun alignStamps(serverTime: Long) {
        for (out in store.outboxes(EntityType.PAYEE)) {
            if (KEY_FIELDS.none { name -> out.fields[name].let { it != null && it.t.wallMillis > serverTime + SyncLimits.CLOCK_SKEW_CLAMP_MILLIS } }) continue
            val known = store.shadow(EntityType.PAYEE, out.id)?.filterKeys { it in KEY_FIELDS }?.values?.maxOfOrNull { it.t }
            val aligned = out.fields.mapValues { (name, field) ->
                val stamp = field.t.copy(wallMillis = serverTime)
                when {
                    name !in KEY_FIELDS || field.t.wallMillis <= serverTime -> field
                    known != null && stamp <= known -> field.copy(t = stamp.copy(wallMillis = known.wallMillis + 1))
                    else -> field.copy(t = stamp)
                }
            }
            store.setOutbox(EntityType.PAYEE, out.id, aligned, out.rejected)
        }
    }

    /**
     * What may be sent of [outbox]: a give-up stays here until the server is known to have the later claim. That claim may
     * still be rejected, and the key would be left to nobody. Without the time of the server ([serverTimeKnown]) none is sent.
     */
    fun sendable(outbox: List<OutboxEntry>, serverTimeKnown: Boolean): List<OutboxEntry> {
        val latest by lazy { latestConfirmed() }
        return outbox.mapNotNull { out ->
            val own = givenUp(out)
            if (own == null || (serverTimeKnown && latest.getValue(own.key) > own)) out else out.copy(fields = out.fields - KEY_FIELDS).takeIf { it.fields.isNotEmpty() }
        }
    }

    /** Whether a give-up waits in the outbox and the server already has the later claim. */
    fun hasSendable(): Boolean {
        val waiting = store.outboxes(EntityType.PAYEE).filter { !it.rejected }.mapNotNull(::givenUp)
        if (waiting.isEmpty()) return false
        val latest = latestConfirmed()
        return waiting.any { latest.getValue(it.key) > it }
    }

    /** The claim of the server that [out] gives up; `null` — [out] is an ordinary edit. */
    private fun givenUp(out: OutboxEntry): Claim? {
        if (out.type != EntityType.PAYEE || KEY_FIELDS.any { it !in out.fields }) return null
        val known = store.shadow(EntityType.PAYEE, out.id) ?: return null
        return if (isGiveUp(out.fields, known)) claim(out.id, known, null) else null
    }

    private fun latestConfirmed(): Map<Key, Claim> =
        store.shadows(EntityType.PAYEE).mapNotNull { (id, fields) -> claim(id, fields, null) }.groupBy { it.key }.mapValues { it.value.max() }

    private fun claim(id: String, server: FieldMap?, out: OutboxEntry?): Claim? {
        val pending = out?.fields?.takeIf { fields -> KEY_FIELDS.any { it in fields } && !isGiveUp(fields, server) }
            ?.let { complete(id, it).filterKeys { name -> name in KEY_FIELDS } }
        val known = server?.filterKeys { it in KEY_FIELDS }.orEmpty()
        val fields = when {
            pending == null -> known
            known.isEmpty() -> pending
            else -> RecordMerge.merge(record(id, known), record(id, pending), EntitySchemas.of(EntityType.PAYEE)).record.fields
        }
        return fields.key()?.let { Claim(id, it, fields.keyStamp()) }
    }

    private fun giveUp(claim: Claim, out: OutboxEntry?) {
        val stamp = claim.stamp.next()
        store.setOutbox(EntityType.PAYEE, claim.payeeId, out?.fields.orEmpty() + KEY_FIELDS.associateWith { FieldValue(JsonNull, stamp) })
    }

    /** The holder may have given the key up here before a claim it lost to turned out to be older. */
    private fun keep(holder: Claim, out: OutboxEntry?, server: FieldMap?, arrives: Boolean) {
        if (out == null || !isGiveUp(out.fields, server)) return
        store.setOutbox(EntityType.PAYEE, holder.payeeId, out.fields - KEY_FIELDS, out.rejected)
        if (!arrives) q.setPayeeKey(holder.key.source.jsonPrimitive.content, holder.key.id.jsonPrimitive.content, holder.payeeId)
    }

    private fun isGiveUp(fields: FieldMap, server: FieldMap?): Boolean {
        if (server?.key() == null) return false
        val stamp = server.keyStamp().next()
        return KEY_FIELDS.all { fields[it] == FieldValue(JsonNull, stamp) }
    }

    private fun record(id: String, fields: FieldMap) = SyncRecord(EntityType.PAYEE, id, fields)

    private fun FieldMap.key(): Key? {
        val source = get("externalSource")?.v ?: return null
        val id = get("externalId")?.v ?: return null
        return if (source is JsonNull || id is JsonNull) null else Key(source, id)
    }

    /** Fields of the group may carry different stamps: the group is as late as its latest field, as in [RecordMerge]. */
    private fun FieldMap.keyStamp(): Hlc = KEY_FIELDS.maxOf { getValue(it).t }

    /** Right after this stamp and before any other one of the same device, whose next stamp has a bigger counter. */
    private fun Hlc.next(): Hlc = copy(node = "$node-0")

    private companion object {
        val KEY_FIELDS = setOf("externalSource", "externalId")
    }
}
