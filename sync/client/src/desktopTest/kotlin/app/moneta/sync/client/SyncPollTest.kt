package app.moneta.sync.client

import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.protocol.api.PushRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private class CountingApi(private val real: SyncApi, private val calls: MutableList<String>) : SyncApi by real {
    override suspend fun pull(server: String, token: String, after: Long, limit: Int) = real.pull(server, token, after, limit).also { calls += "pull" }

    override suspend fun push(server: String, token: String, request: PushRequest) = real.push(server, token, request).also { calls += "push" }

    override suspend fun family(server: String, token: String) = real.family(server, token).also { calls += "family" }
}

class SyncPollTest {
    private val server = TestServer()
    private val start = System.currentTimeMillis()
    private val calls = mutableListOf<String>()
    private val owner = TestClient("owner", start)
    private val tab = TestClient("tab", start, wrapApi = { CountingApi(it, calls) })

    @AfterTest
    fun tearDown() {
        owner.close()
        tab.close()
        server.close()
    }

    private suspend fun connect() {
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        tab.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tab")
        tab.engine.sync()
        calls.clear()
    }

    private suspend fun TestClient.addAccount(name: String) = accounts.create(
        AccountInput(name, AccountType.CARD, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 12, 1), null),
    )

    private suspend fun TestClient.names() = accounts.observeAccounts().first().map { it.name }

    @Test
    fun `WHEN there is no news EXPECT one request and the time of the sync moved`() = runBlocking {
        // Prepare
        connect()
        tab.advance(1)
        val expected = listOf("pull") to tab.clock.millis

        // Do
        tab.engine.poll()
        val actual = calls.toList() to (tab.engine.status.value as SyncStatus.Connected).lastSyncAt

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family has changed something EXPECT it received`() = runBlocking {
        // Prepare
        connect()
        owner.addAccount("Общая")
        owner.engine.sync()
        val expected = listOf("Общая")

        // Do
        tab.engine.poll()
        val actual = tab.names()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN something waits to be sent EXPECT it sent`() = runBlocking {
        // Prepare
        connect()
        tab.addAccount("Моя")
        val expected = listOf("Моя")

        // Do
        tab.engine.poll()
        owner.engine.sync()
        val actual = owner.names()

        // Check
        assertEquals(expected, actual)
    }
}
