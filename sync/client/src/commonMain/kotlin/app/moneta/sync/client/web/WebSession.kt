package app.moneta.sync.client.web

import app.moneta.sync.client.SyncTokenStore
import app.moneta.sync.protocol.api.SessionResponse
import kotlinx.serialization.Serializable

/** The sign-in a tab works under. The secret of it is in a cookie the page cannot read, `session.token` only names the device. */
@Serializable
data class StoredWebSession(val server: String, val session: SessionResponse)

/** Of this page load only: every page asks the server whose sign-in the browser keeps. */
class WebSessionStore {
    private var session: StoredWebSession? = null

    fun load(): StoredWebSession? = session

    fun save(session: StoredWebSession) {
        this.session = session
    }

    fun clear() {
        session = null
    }
}

/** The sync token of a web tab is the token of its session; clearing it forgets the whole session. */
class WebSessionTokenStore(private val store: WebSessionStore) : SyncTokenStore {
    override suspend fun read(): String? = store.load()?.session?.token

    override suspend fun save(token: String) {
        val stored = store.load() ?: return
        if (stored.session.token != token) store.save(stored.copy(session = stored.session.copy(token = token)))
    }

    override suspend fun clear() = store.clear()
}
