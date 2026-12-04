package app.moneta.feature.widgets

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One load per refresh stamp: every composition of a widget (one per size, one per instance) asks for the same stamp
 * and shares a single running load. An entry is reused for [ttlMillis] only, so a later redraw with the same stamp
 * (a resize, a new instance with stamp 0) reads fresh data.
 */
class StampedCache<T : Any>(
    private val scope: CoroutineScope,
    private val ttlMillis: Long,
    private val now: () -> Long,
) {
    private class Entry<T>(val stamp: Long, val startedAt: Long, val value: Deferred<T>)

    private val mutex = Mutex()
    private var current: Entry<T>? = null

    suspend fun get(stamp: Long, load: suspend () -> T): T {
        val entry = mutex.withLock {
            val cached = current
            val time = now()
            if (cached != null && cached.stamp == stamp && time - cached.startedAt < ttlMillis) {
                cached
            } else {
                Entry(stamp, time, scope.async { load() }).also { current = it }
            }
        }
        return entry.value.await()
    }
}
