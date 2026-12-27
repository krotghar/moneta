package app.moneta.web

import app.moneta.app.LostScreenPage
import app.moneta.app.OpenWork
import app.moneta.app.ScreenRecovery
import app.moneta.sync.client.engine.SyncEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock

private const val SEND_MILLIS = 15_000L

/** Where the page was when it was loaded again because of a lost context: read once, by the page that follows. */
internal class ScreenLostMark(val section: Int?, val at: Long?)

internal fun takeScreenLostMark(): ScreenLostMark {
    val parts = takeMark()?.split(' ').orEmpty()
    return ScreenLostMark(parts.getOrNull(1)?.toIntOrNull(), parts.getOrNull(0)?.toLongOrNull())
}

/** Call before Compose makes its canvas. */
internal fun CoroutineScope.recoverLostScreen(work: OpenWork, engine: SyncEngine, mark: ScreenLostMark) {
    onContextLost {
        val now = { Clock.System.now().toEpochMilliseconds() }
        val page = BrowserPage { "${now()} ${work.section ?: ""}" }
        val recovery = ScreenRecovery(
            work = work,
            page = page,
            send = { withTimeoutOrNull(SEND_MILLIS) { engine.syncOnce() } },
            unsent = engine::changesOnlyHere,
            now = now,
            lastReload = mark.at,
        )
        launch { recovery.run() }
    }
}

private class BrowserPage(private val mark: () -> String) : LostScreenPage {
    override suspend fun awaitVisible() {
        val visible = CompletableDeferred<Unit>()
        whenVisible { visible.complete(Unit) }
        visible.await()
    }

    override fun say(text: String, offerReload: Boolean) = sayScreenLost(text, offerReload, ::reload)

    override fun reload() = reloadWith(mark())
}

/** The canvas is in a shadow root and may be made anew, and the event does not bubble: it is caught where a context is made. */
private fun onContextLost(action: () -> Unit): Unit = js(
    """{
    let told = false;
    const make = HTMLCanvasElement.prototype.getContext;
    HTMLCanvasElement.prototype.getContext = function (type, ...rest) {
        const context = make.call(this, type, ...rest);
        if (context && String(type).startsWith('webgl') && !this.monetaWatched) {
            this.monetaWatched = true;
            this.addEventListener('webglcontextlost', () => { if (!told && this.isConnected) { told = true; action(); } });
        }
        return context;
    };
}""",
)

private fun whenVisible(action: () -> Unit): Unit = js(
    """{
    const check = () => {
        if (document.visibilityState !== 'visible') return;
        document.removeEventListener('visibilitychange', check);
        action();
    };
    document.addEventListener('visibilitychange', check);
    check();
}""",
)

private fun sayScreenLost(text: String, offerReload: Boolean, onReload: () -> Unit): Unit =
    js("{ monetaScreenLost(text, offerReload, onReload); }")

private fun reloadWith(mark: String): Unit = js("{ sessionStorage.setItem('moneta.screenLost', mark); location.reload(); }")

private fun takeMark(): String? =
    js("(() => { const mark = sessionStorage.getItem('moneta.screenLost'); sessionStorage.removeItem('moneta.screenLost'); return mark; })()")
