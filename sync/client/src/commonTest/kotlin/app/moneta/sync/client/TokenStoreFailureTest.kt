package app.moneta.sync.client

import app.cash.sqldelight.db.SqlDriver
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.client.engine.SyncProblem
import app.moneta.sync.client.engine.SyncResult
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.client.store.SyncLocal
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.RatesResponse
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.api.SessionResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val T0 = 1_900_000_000_000L
private const val MEMBER = "00000000-0000-0000-0000-00000000a001"
private val session = SessionResponse("family", MEMBER, "device", Role.MEMBER, "secret", T0)

private class BrokenTokenStore : SyncTokenStore {
    var token: String? = null
    var broken = false

    override suspend fun read(): String? = if (broken) error("The store is locked") else token

    override suspend fun save(token: String) {
        this.token = token
    }

    override suspend fun clear() {
        if (broken) error("The store is locked")
        token = null
    }
}

private class RefusingApi(real: SyncApi, private val onPull: () -> Unit) : SyncApi by real {
    override suspend fun pull(server: String, token: String, after: Long, limit: Int): PullResponse {
        onPull()
        throw SyncApiException(401, "unauthorized")
    }

    override suspend fun rates(server: String, token: String, after: Long, limit: Int): RatesResponse {
        onPull()
        throw SyncApiException(401, "unauthorized")
    }
}

/** A token store that throws, as the Keychain does. */
class TokenStoreFailureTest {
    private val tokens = BrokenTokenStore()
    private var onPull: () -> Unit = {}
    private val client = TestClient("tokens", T0, tokens = tokens, wrapApi = { api -> RefusingApi(api) { onPull() } })

    @AfterTest
    fun tearDown() = client.close()

    private suspend fun joinFamily() {
        client.database.transaction {
            SyncLocal(client.database.syncQueries).apply {
                serverUrl = "http://family.test"
                familyId = session.familyId
                deviceId = session.deviceId
            }
        }
        tokens.save(session.token)
        client.engine.load()
    }

    @Test
    fun `WHEN the token cannot be read EXPECT the cycle reports it and the device stays in the family`() = runTest {
        // Prepare
        joinFamily()
        tokens.broken = true
        val expected = Triple(SyncResult(ok = false, received = 0), SyncProblem.Failure("The store is locked"), true)

        // Do
        val result = client.engine.syncOnce()
        val actual = Triple(result, (client.engine.status.value as? SyncStatus.Connected)?.problem, client.engine.isActive())

        // Check
        assertEquals<Any?>(expected, actual)
    }

    @Test
    fun `WHEN the server refuses the device and the token cannot be cleared EXPECT the device revoked`() = runTest {
        // Prepare
        joinFamily()
        onPull = { tokens.broken = true }
        val expected = SyncStatus.Revoked

        // Do
        client.engine.syncOnce()
        val actual = client.engine.status.value

        // Check
        assertEquals<Any?>(expected, actual)
    }

    @Test
    fun `WHEN the token of a revoked device survives and the app starts again EXPECT it never sent`() = runTest {
        // Prepare
        joinFamily()
        onPull = { tokens.broken = true }
        client.engine.syncOnce()
        tokens.broken = false
        var requests = 0
        val counting = RefusingApi(client.api) { requests++ }
        val restarted = SyncEngine(client.database, client.get<SqlDriver>(), counting, tokens, client.clock, Dispatchers.Default)
        val expected = Triple(session.token, SyncStatus.Revoked, 0)

        // Do
        restarted.load()
        restarted.syncOnce()
        restarted.poll()
        restarted.syncRates { }
        val actual = Triple(tokens.token, restarted.status.value, requests)

        // Check
        assertEquals<Any?>(expected, actual)
    }

    @Test
    fun `WHEN a token is left without a family EXPECT it forgotten`() = runTest {
        // Prepare
        tokens.save("of a deleted installation")
        val expected: String? = null

        // Do
        client.engine.forgetOrphanToken()
        val actual = tokens.token

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the device is in a family EXPECT its token kept`() = runTest {
        // Prepare
        joinFamily()
        val expected = session.token

        // Do
        client.engine.forgetOrphanToken()
        val actual = tokens.token

        // Check
        assertEquals(expected, actual)
    }
}
