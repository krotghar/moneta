package app.moneta.sync.client.web

/**
 * A duplicated browser tab gets a copy of the tab's `sessionStorage`, and with it the same device: the copy must not
 * run as that device while the original tab is open.
 */
fun interface WebTabLock {
    /** Holds [deviceId] for this page until it closes; `false` — another open tab holds it. */
    suspend fun hold(deviceId: String): Boolean
}
