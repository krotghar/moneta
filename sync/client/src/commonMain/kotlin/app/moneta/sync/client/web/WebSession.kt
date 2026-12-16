package app.moneta.sync.client.web

import app.moneta.sync.client.SyncTokenStore
import app.moneta.sync.protocol.api.SessionResponse
import kotlinx.serialization.Serializable

/** What a web tab keeps between reloads: its database lives in memory, so after a reload it signs in again with this. */
@Serializable
data class StoredWebSession(val server: String, val session: SessionResponse)

interface WebSessionStore {
    fun load(): StoredWebSession?
    fun save(session: StoredWebSession)
    fun clear()
}

class InMemoryWebSessionStore(private var session: StoredWebSession? = null) : WebSessionStore {
    override fun load(): StoredWebSession? = session
    override fun save(session: StoredWebSession) {
        this.session = session
    }
    override fun clear() {
        session = null
    }
}

/** The sync token of a web tab is the token of its stored session; clearing it forgets the whole session. */
class WebSessionTokenStore(private val store: WebSessionStore) : SyncTokenStore {
    override suspend fun read(): String? = store.load()?.session?.token

    override suspend fun save(token: String) {
        val stored = store.load() ?: return
        if (stored.session.token != token) store.save(stored.copy(session = stored.session.copy(token = token)))
    }

    override suspend fun clear() = store.clear()
}
