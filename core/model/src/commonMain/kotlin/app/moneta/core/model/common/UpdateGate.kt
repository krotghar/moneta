package app.moneta.core.model.common

/** What sync needs from app updating: the installed version may be too old to talk to the server. */
interface UpdateGate {
    /** The server requires a newer app version: sync must not run until the app is updated. */
    suspend fun blocksSync(): Boolean

    /** The sync server refused this app version (HTTP 426). */
    fun onServerOutdated()

    companion object {
        val None: UpdateGate = object : UpdateGate {
            override suspend fun blocksSync(): Boolean = false

            override fun onServerOutdated() = Unit
        }
    }
}
