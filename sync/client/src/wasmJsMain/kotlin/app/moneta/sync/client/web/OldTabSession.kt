package app.moneta.sync.client.web

import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.api.SyncNetworkException
import app.moneta.sync.protocol.api.SyncJson

/**
 * Up to 1.3.3 a tab kept its token in `sessionStorage`, as a device of its own. The browser signs in anew, so that device
 * leaves the family. Offline it stays until the server drops it for being idle.
 */
suspend fun dropOldTabSession(api: SyncApi) {
    val old = takeOldSession()?.let { runCatching { SyncJson.decodeFromString(StoredWebSession.serializer(), it) }.getOrNull() } ?: return
    try {
        api.revokeDevice(old.server, old.session.token, old.session.deviceId)
    } catch (_: SyncApiException) {
    } catch (_: SyncNetworkException) {
    }
}

private fun takeOldSession(): String? = js(
    "(() => { const old = sessionStorage.getItem('moneta.session'); sessionStorage.removeItem('moneta.session'); return old; })()",
)
