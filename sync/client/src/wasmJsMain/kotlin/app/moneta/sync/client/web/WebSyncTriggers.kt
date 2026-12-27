package app.moneta.sync.client.web

import app.moneta.sync.client.SyncScheduler
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.client.retryUnsent
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Browser events of a signed-in tab: sync when the tab is visible again or the network is back, and the browser's «leave the page?» while
 * edits are not on the server, unsent or rejected (the database lives in memory, a closed tab loses them). Suspends while the app runs.
 */
suspend fun runWebSyncTriggers(scheduler: SyncScheduler, engine: SyncEngine): Nothing = coroutineScope {
    val visible = Channel<Unit>(Channel.CONFLATED)
    val onVisible = addVisibleListener { visible.trySend(Unit) }
    val onUnload = addBeforeUnloadListener { engine.closingLosesChanges() }
    try {
        launch { for (event in visible) scheduler.syncNow() }
        launch { retryUnsent(engine.status) { scheduler.syncNow() } }
        awaitCancellation()
    } finally {
        removeListener(onVisible, onUnload)
    }
}

private fun addVisibleListener(onVisible: () -> Unit): JsAny = js(
    "{ const h = () => { if (document.visibilityState === 'visible') onVisible(); }; document.addEventListener('visibilitychange', h); window.addEventListener('online', h); return h; }",
)

private fun addBeforeUnloadListener(hasUnsent: () -> Boolean): JsAny = js(
    "{ const h = (e) => { if (hasUnsent()) { e.preventDefault(); e.returnValue = ''; } }; window.addEventListener('beforeunload', h); return h; }",
)

private fun removeListener(onVisible: JsAny, onUnload: JsAny): Unit = js(
    "{ document.removeEventListener('visibilitychange', onVisible); window.removeEventListener('online', onVisible); window.removeEventListener('beforeunload', onUnload); }",
)
