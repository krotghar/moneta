package app.moneta.sync.client.engine

import app.moneta.sync.client.store.OutboxEntry
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.api.SyncLimits

/**
 * The server pulls stamps far ahead of its clock back to its own time and does not say so. The device would go on
 * comparing with a stamp the family does not have, so such stamps are brought to the time of the server here, before they
 * are sent, and stay so in the outbox. Call inside a transaction.
 */
internal class ServerStamps(private val store: SyncStore) {

    fun align(out: OutboxEntry, serverTime: Long): OutboxEntry {
        if (out.fields.values.none { it.t.isAheadOf(serverTime) }) return out
        val shadow = store.shadow(out.type, out.id).orEmpty()
        val aligned = out.fields.mapValues { (name, field) ->
            if (field.t.isAheadOf(serverTime)) {
                field.copy(t = field.t.copy(wallMillis = serverTime).above(shadow[name]?.t))
            } else {
                field
            }
        }
        store.setOutbox(out.type, out.id, aligned, out.rejected)
        return out.copy(fields = aligned)
    }
}

internal fun Hlc.isAheadOf(serverTime: Long): Boolean = wallMillis > serverTime + SyncLimits.CLOCK_SKEW_CLAMP_MILLIS

/** This stamp, or one right after [known] when it would lose to it. */
internal fun Hlc.above(known: Hlc?): Hlc = if (known != null && this <= known) copy(wallMillis = known.wallMillis + 1) else this
