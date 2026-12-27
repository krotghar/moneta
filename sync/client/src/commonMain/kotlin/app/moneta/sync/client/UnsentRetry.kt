package app.moneta.sync.client

import app.moneta.sync.client.engine.SyncProblem
import app.moneta.sync.client.engine.SyncStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

private const val RETRY_MILLIS = 30_000L

/**
 * For a web tab, which loses its edits when closed: while they wait for a server that does not answer, tries again every
 * [periodMillis] instead of the scheduler's five minutes. Suspends while the app runs.
 */
suspend fun retryUnsent(status: StateFlow<SyncStatus>, periodMillis: Long = RETRY_MILLIS, sync: suspend () -> Unit): Nothing {
    while (true) {
        status.first { it.waitsForServer }
        delay(periodMillis)
        if (status.value.waitsForServer) sync()
    }
}

private val SyncStatus.waitsForServer: Boolean
    get() = this is SyncStatus.Connected && pending > 0 && when (val stopped = problem) {
        is SyncProblem.Network -> true
        is SyncProblem.Server -> stopped.status >= 500
        else -> false
    }
