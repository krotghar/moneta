package app.moneta.core.model.common

/** Server address built into the app at build time (Android — from `BuildConfig`); `null` when there is none. */
fun interface DefaultServerAddress {
    fun get(): String?

    companion object {
        val None = DefaultServerAddress { null }
    }
}

/** The address features should use: the saved family server, otherwise the built-in one. */
fun interface SyncServerAddress {
    suspend fun current(): String?

    companion object {
        val None = SyncServerAddress { null }
    }
}

/** Saved address wins over the built-in one; blank values count as absent; the result has no trailing `/`. */
fun resolveServerAddress(saved: String?, builtIn: String?): String? =
    listOf(saved, builtIn)
        .map { it?.trim()?.trimEnd('/').orEmpty() }
        .firstOrNull { it.isNotEmpty() }
