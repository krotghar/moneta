package app.moneta.sync.client.engine

import app.moneta.core.database.SyncQueries
import app.moneta.sync.client.store.FieldMap
import app.moneta.sync.client.store.OutboxEntry
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.Hlc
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
     * [out] without a give-up the server must not see yet: until it is known to have the later claim, that claim may still
     * be rejected, and the key would be left to nobody.
     */
    fun sendable(out: OutboxEntry): FieldMap {
        if (out.type != EntityType.PAYEE) return out.fields
        val known = store.shadow(EntityType.PAYEE, out.id)
        if (!isGiveUp(out.fields, known)) return out.fields
        val own = Claim(out.id, known!!.key()!!, known.keyStamp())
        val confirmed = store.shadows(EntityType.PAYEE).any { (id, fields) -> fields.key() == own.key && Claim(id, own.key, fields.keyStamp()) > own }
        return if (confirmed) out.fields else out.fields - KEY_FIELDS
    }

    /** Whether a give-up waits in the outbox and the server already has the later claim. */
    fun hasSendable(): Boolean = store.outboxes(EntityType.PAYEE).any { out ->
        !out.rejected && isGiveUp(out.fields, store.shadow(EntityType.PAYEE, out.id)) && KEY_FIELDS.all { it in sendable(out) }
    }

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
