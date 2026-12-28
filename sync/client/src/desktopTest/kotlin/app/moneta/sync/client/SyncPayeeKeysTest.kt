package app.moneta.sync.client

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.api.SyncNetworkException
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.client.store.SyncLocal
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.RejectReason
import app.moneta.sync.protocol.api.Rejection
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val day = LocalDate(2026, 12, 1)

/** The settled import key against a real server: what is sent, what the server keeps, what a stuck device gets back. */
class SyncPayeeKeysTest {
    /** Counts the records sent, rejects the chosen ones, loses an answer, runs [beforeGiveUp] once, before the first push that clears a key of the server. */
    private class PushSpy(private val delegate: SyncApi) : SyncApi by delegate {
        var sent = 0
        var rejects: (SyncRecord) -> Boolean = { false }
        var loseAnswer = false
        var clears: (SyncRecord) -> Boolean = { false }
        var beforeGiveUp: suspend () -> Unit = {}

        override suspend fun push(server: String, token: String, request: PushRequest): PushResponse {
            if (request.records.any(clears)) beforeGiveUp.also { beforeGiveUp = {} }()
            sent += request.records.size
            val (refused, passed) = request.records.partition(rejects)
            val response = delegate.push(server, token, PushRequest(passed))
            if (loseAnswer.also { loseAnswer = false }) throw SyncNetworkException(java.io.IOException("Answer lost"))
            return response.copy(rejected = response.rejected + refused.map { Rejection(it.type, it.id, RejectReason.INVALID_VALUE) })
        }
    }

    private val server = TestServer()
    private val start = System.currentTimeMillis()
    private val owner = TestClient("owner", start, wrapApi = ::PushSpy)
    private val member = TestClient("member", start, wrapApi = ::PushSpy)
    private val ref = ExternalRef(ExternalSource.ZENMONEY, "m-1")
    private val TestClient.spy get() = api as PushSpy

    @AfterTest
    fun tearDown() {
        owner.close()
        member.close()
        server.close()
    }

    /** The account and the payees A (with the key), B and C, known to both devices. */
    private suspend fun family(): Pair<AccountId, List<PayeeId>> {
        val account = owner.accounts.create(AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, day, null))
        val payees = listOf(owner.payees.create("A", ref), owner.payees.create("B"), owner.payees.create("C"))
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")
        return account to payees
    }

    private suspend fun TestClient.pay(account: AccountId, payee: PayeeId): OperationId =
        operations.create(OperationInput(day, OperationDetails.Expense(account, 1_000, null, payee), null, emptySet()))

    private suspend fun serverRecords() = owner.api.pull(server.url, owner.tokens.read()!!, 0, 1_000).records

    private suspend fun serverKey(id: PayeeId): FieldValue = serverRecords().first { it.id == id.value.toString() }.fields.getValue("externalId")

    private suspend fun serverRevision() = serverRecords().maxOf { it.revision!! }

    private fun TestClient.problem() = (engine.status.value as SyncStatus.Connected).problem

    private suspend fun TestClient.holder() = payees.findByExternalRef(ref)?.id

    @Test
    fun `WHEN merges are settled EXPECT the server keeps the give-up with the stamp of the lost claim and the later claim`() = runBlocking {
        // Prepare
        val (_, payees) = family()
        val (a, b, c) = payees
        owner.advance(1)
        owner.payees.merge(a, b)
        owner.engine.sync()
        val lost = serverKey(b).t
        member.advance(2)
        member.payees.merge(a, c)
        val expected = Triple(FieldValue(JsonNull, Hlc(lost.wallMillis, lost.counter, "${lost.node}-0")), JsonPrimitive("m-1"), 0L)

        // Do
        // One cycle is enough: the later claim goes first, the give-up follows once it is confirmed.
        member.engine.sync()
        val actual = Triple(serverKey(b), serverKey(c).v, member.engine.changesOnlyHere())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merges are settled EXPECT two more cycles of every device send nothing and keep the revision`() = runBlocking {
        // Prepare
        val (_, payees) = family()
        val (a, b, c) = payees
        owner.advance(1)
        owner.payees.merge(a, b)
        member.advance(2)
        member.payees.merge(a, c)
        val devices = listOf(owner, member)
        devices.forEach { it.engine.sync() }
        devices.forEach { it.engine.sync() }
        val expected = List(4) { 0 } to serverRevision()

        // Do
        val sent = List(2) { devices }.flatten().map { device ->
            device.spy.sent = 0
            device.engine.sync()
            device.spy.sent
        }
        val actual = sent to serverRevision()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an ordinary merge and its return arrive EXPECT the other device receives both payees each time and sends nothing`() = runBlocking {
        // Prepare
        val (_, payees) = family()
        val (a, b) = payees
        member.spy.sent = 0
        val expected = listOf(b to 2, a to 2) to 0

        // Do
        owner.advance(1)
        val merge = owner.payees.merge(a, b)
        owner.engine.sync()
        val merging = member.engine.syncOnce().received
        val merged = member.holder()
        owner.advance(1)
        owner.payees.unmerge(merge)
        owner.engine.sync()
        val returning = member.engine.syncOnce().received
        val actual = listOf(merged to merging, member.holder() to returning) to member.spy.sent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the answer to a give-up is lost EXPECT the next cycles settle the key on every device`() = runBlocking {
        // Prepare
        val (_, payees) = family()
        val (a, b, c) = payees
        owner.advance(1)
        owner.payees.merge(a, b)
        owner.engine.sync()
        member.advance(2)
        member.payees.merge(a, c)
        member.spy.clears = { it.id == b.value.toString() && it.fields["externalId"]?.v == JsonNull }
        member.spy.beforeGiveUp = { member.spy.loseAnswer = true }
        val expected = listOf(JsonNull, c, c, 0L)

        // Do
        repeat(2) { listOf(member, owner).forEach { it.engine.sync() } }
        val actual = listOf(serverKey(b).v, owner.holder(), member.holder(), member.engine.changesOnlyHere())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the clock is far ahead and the answer to a merge is lost EXPECT the key not lost to the family`() = runBlocking {
        // Prepare
        val (_, payees) = family()
        val (a, b, c) = payees
        val expected = listOf(b, b, b)

        // Do
        // The server pulls the stamps of the member back to its own time, but the member does not learn it.
        member.advance(10)
        member.payees.merge(a, c)
        member.spy.loseAnswer = true
        member.engine.sync()
        owner.advance(1)
        owner.payees.merge(a, b)
        repeat(3) { listOf(owner, member).forEach { it.engine.sync() } }
        val onServer = payees.singleOrNull { serverKey(it).v == JsonPrimitive("m-1") }
        val actual = listOf(onServer, owner.holder(), member.holder())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the clock is far behind and the answer to a merge is lost EXPECT one holder on every device and nothing waiting`() = runBlocking {
        // Prepare
        val (_, payees) = family()
        val (a, b, c) = payees
        val expected = listOf(b, b, b, 0L)

        // Do
        member.advance(-10)
        member.payees.merge(a, c)
        member.spy.loseAnswer = true
        member.engine.sync()
        owner.advance(1)
        owner.payees.merge(a, b)
        repeat(3) { listOf(owner, member).forEach { it.engine.sync() } }
        val onServer = payees.singleOrNull { serverKey(it).v == JsonPrimitive("m-1") }
        val actual = listOf(onServer, owner.holder(), member.holder(), member.engine.changesOnlyHere())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the later holder gets another key at the same time EXPECT operations kept and devices agree on that key`() = runBlocking {
        // Prepare
        val second = ExternalRef(ExternalSource.ZENMONEY, "m-2")
        val e = owner.payees.create("E", second)
        val (account, payees) = family()
        val (a, b, c) = payees
        listOf(a, e).forEach { owner.pay(account, it) }
        owner.engine.sync()
        member.engine.sync()
        owner.advance(1)
        owner.payees.merge(a, b)
        owner.engine.sync()
        // The first key is left to nobody: a payee holds one key, and the later one replaces it.
        val state = listOf(listOf(c, c), null, c, null)
        val expected = List(3) { state }

        // Do
        member.advance(2)
        member.payees.merge(a, c)
        owner.advance(3)
        owner.payees.merge(e, c)
        repeat(3) { listOf(member, owner).forEach { it.engine.sync() } }
        val actual = TestClient("fresh", start).use { fresh ->
            fresh.engine.join(server.url, owner.engine.createInvite().code, "Third", "New phone")
            listOf(owner, member, fresh).map { device ->
                val shown = device.operations.observeOperations(OperationFilter()).first().map { (it.details as OperationDetails.Expense).payeeId }
                listOf(shown, device.holder(), device.payees.findByExternalRef(second)?.id, device.problem())
            }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server rejects the later claim EXPECT the earlier holder keeps the key in the family`() = runBlocking {
        // Prepare
        val (_, payees) = family()
        val (a, b, c) = payees
        owner.advance(1)
        owner.payees.merge(a, b)
        owner.engine.sync()
        member.advance(2)
        member.payees.merge(a, c)
        member.spy.rejects = { it.id == c.value.toString() }
        val expected = listOf(JsonPrimitive("m-1"), b, b)

        // Do
        repeat(2) {
            member.engine.sync()
            owner.engine.sync()
        }
        val actual = TestClient("fresh", start).use { fresh ->
            fresh.engine.join(server.url, owner.engine.createInvite().code, "Third", "New phone")
            listOf(serverKey(b).v, owner.holder(), fresh.holder())
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rejected claim is accepted later EXPECT the earlier holder gives the key up then`() = runBlocking {
        // Prepare
        val (_, payees) = family()
        val (a, b, c) = payees
        owner.advance(1)
        owner.payees.merge(a, b)
        owner.engine.sync()
        member.advance(2)
        member.payees.merge(a, c)
        member.spy.rejects = { it.id == c.value.toString() }
        member.engine.sync()
        member.spy.rejects = { false }
        val expected = listOf(JsonNull, c, c, 0L)

        // Do
        member.payees.rename(c, "Renamed")
        member.engine.sync()
        owner.engine.sync()
        val actual = listOf(serverKey(b).v, owner.holder(), member.holder(), member.engine.changesOnlyHere())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the holder takes another key right after the lost claim EXPECT both keys alive everywhere in either order of arrival`() = runBlocking {
        // Prepare
        val (_, payees) = family()
        val (a, b, c) = payees
        owner.advance(1)
        owner.payees.merge(a, b)
        owner.engine.sync()
        val lost = serverRecords().first { it.id == b.value.toString() }
        val next = lost.fields.getValue("externalId").t.let { it.copy(counter = it.counter + 1) }
        val taken = lost.copy(
            fields = lost.fields + ("externalId" to FieldValue(JsonPrimitive("m-2"), next)) + ("externalSource" to FieldValue(JsonPrimitive("ZENMONEY"), next)),
            revision = null,
        )
        suspend fun take() = owner.api.push(server.url, owner.tokens.read()!!, PushRequest(listOf(taken)))
        val second = ExternalRef(ExternalSource.ZENMONEY, "m-2")
        val expected = true to List(2) { c to b }

        // Do
        // The give-up of the member reaches the server after the new key, then the same key is sent once more.
        member.advance(2)
        member.payees.merge(a, c)
        var giveUpSent = false
        member.spy.clears = { it.id == b.value.toString() && it.fields["externalId"]?.v == JsonNull }
        member.spy.beforeGiveUp = {
            giveUpSent = true
            take()
        }
        member.engine.sync()
        take()
        repeat(2) { listOf(owner, member).forEach { it.engine.sync() } }
        val actual = giveUpSent to listOf(owner, member).map { it.holder() to it.payees.findByExternalRef(second)?.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an updated device already has stuck records EXPECT one cycle shows the payee and its operation and clears the problem`() = runBlocking {
        // Prepare
        val (account, payees) = family()
        val (a, b, c) = payees
        val operation = owner.pay(account, a)
        owner.advance(1)
        owner.payees.merge(a, b)
        owner.engine.sync()
        member.engine.sync()
        // What an older version leaves: the family has the later merge, this device has pulled it and could not write it.
        val token = owner.tokens.read()!!
        val claim = Hlc(start + 180_000, 0, "tablet")
        val records = serverRecords()
        val newcomer = "00000000-0000-0000-0000-0000000000c9"
        val moved = records.first { it.id == operation.value.toString() }
        val payee = records.first { it.id == c.value.toString() }
        owner.api.push(server.url, token, PushRequest(listOf(
            payee.copy(id = newcomer, revision = null, fields = payee.fields + mapOf(
                "externalSource" to FieldValue(JsonPrimitive("ZENMONEY"), claim), "externalId" to FieldValue(JsonPrimitive("m-1"), claim),
            )),
            moved.copy(revision = null, fields = moved.fields + ("payeeId" to FieldValue(JsonPrimitive(newcomer), claim))),
        )))
        val page = owner.api.pull(server.url, token, records.maxOf { it.revision!! }, 100)
        member.database.transaction {
            SyncStore(member.database.syncQueries).addInbox(page.records)
            SyncLocal(member.database.syncQueries).cursor = page.after
        }
        val expected = listOf(newcomer, newcomer, null, JsonNull)

        // Do
        member.engine.sync()
        val shown = member.operations.observeOperations(OperationFilter()).first().single().details as OperationDetails.Expense
        val actual = listOf(member.holder()?.value?.toString(), shown.payeeId?.value?.toString(), member.problem(), serverKey(b).v)

        // Check
        assertEquals(expected, actual)
    }
}
