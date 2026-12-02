package app.moneta.sync.client

/** Device token of the sync server: outside the database and the backup (Keystore / file 600), like the Zenmoney token. */
interface SyncTokenStore {
    suspend fun read(): String?
    suspend fun save(token: String)
    suspend fun clear()
}

/** Keeps the token in memory: tests and previews. */
class InMemorySyncTokenStore(private var token: String? = null) : SyncTokenStore {
    override suspend fun read(): String? = token
    override suspend fun save(token: String) {
        this.token = token
    }
    override suspend fun clear() {
        token = null
    }
}
