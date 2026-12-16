package app.moneta.sync.client.web

import app.moneta.sync.protocol.api.SyncJson

/** `sessionStorage`: survives a reload of this tab, a new tab starts with a new code, closing the tab forgets it. */
class SessionStorageWebSessionStore(private val key: String = "moneta.session") : WebSessionStore {
    override fun load(): StoredWebSession? =
        sessionGet(key)?.let { runCatching { SyncJson.decodeFromString(StoredWebSession.serializer(), it) }.getOrNull() }

    override fun save(session: StoredWebSession) = sessionSet(key, SyncJson.encodeToString(StoredWebSession.serializer(), session))

    override fun clear() = sessionRemove(key)
}

private fun sessionGet(key: String): String? = js("window.sessionStorage.getItem(key)")

private fun sessionSet(key: String, value: String): Unit = js("window.sessionStorage.setItem(key, value)")

private fun sessionRemove(key: String): Unit = js("window.sessionStorage.removeItem(key)")
