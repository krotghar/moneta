package app.moneta.sync.client.web

import kotlinx.coroutines.await
import kotlin.js.Promise

/**
 * Web Locks: the lock lives as long as the page. A reload frees it a moment after the old page is gone, so the new
 * page waits up to [waitMillis] for it; a browser without Web Locks (or outside a secure context) cannot tell.
 */
class NavigatorWebTabLock(private val waitMillis: Int = 3_000) : WebTabLock {
    override suspend fun hold(deviceId: String): Boolean = holdLock("moneta.device.$deviceId", waitMillis).await<JsBoolean>().toBoolean()
}

private fun holdLock(name: String, waitMillis: Int): Promise<JsBoolean> = js(
    """new Promise((resolve) => {
        const locks = navigator.locks;
        if (!locks) { resolve(true); return; }
        const abort = new AbortController();
        const timer = setTimeout(() => abort.abort(), waitMillis);
        locks.request(name, { signal: abort.signal }, () => { clearTimeout(timer); resolve(true); return new Promise(() => {}); })
            .catch((e) => resolve(e.name !== 'AbortError'));
    })""",
)
