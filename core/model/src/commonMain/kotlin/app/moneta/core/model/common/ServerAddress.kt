package app.moneta.core.model.common

/**
 * Address of our server built into the app at build time (Android — from `BuildConfig`); `null` when there is none.
 * Used only for the update manifest (and the problem-report form); it is never a family sync server.
 */
fun interface UpdateServerAddress {
    fun get(): String?

    companion object {
        val None = UpdateServerAddress { null }
    }
}

/** The saved family server address; `null` when the device does not know one. There is no fallback. */
fun interface SyncServerAddress {
    suspend fun current(): String?

    companion object {
        val None = SyncServerAddress { null }
    }
}

/** Saved address wins over [fallback]; blank values count as absent; the result has no trailing `/`. */
fun resolveServerAddress(saved: String?, fallback: String?): String? =
    listOf(saved, fallback)
        .map { it?.trim()?.trimEnd('/').orEmpty() }
        .firstOrNull { it.isNotEmpty() }
