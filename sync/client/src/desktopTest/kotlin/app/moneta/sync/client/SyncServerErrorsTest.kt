package app.moneta.sync.client

import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.UpdateGate
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationInput
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.engine.SyncProblem
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.ConnectorLoginCodeRequest
import app.moneta.sync.protocol.api.CreateFamilyRequest
import app.moneta.sync.protocol.api.CreateInviteResponse
import app.moneta.sync.protocol.api.JoinRequest
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.ReportLoginApproveRequest
import app.moneta.sync.protocol.api.WebLoginCodeRequest
import app.moneta.sync.protocol.api.WebLoginStartRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)

/** Server errors the engine handles itself: 413 on push, 426 (outdated app), 401 (device revoked). */
class SyncServerErrorsTest {
    private val server = TestServer()
    private val start = System.currentTimeMillis()
    private val faults = FaultySyncApi()
    private val gate = StubUpdateGate()
    private val owner = TestClient("owner", start, wrapApi = { faults.apply { delegate = it } }, updateGate = gate)
    private val member = TestClient("member", start)

    @AfterTest
    fun tearDown() {
        owner.close()
        member.close()
        server.close()
    }

    private suspend fun ownerData() {
        val account = owner.accounts.create(
            AccountInput("Card", AccountType.CARD, AMD, inBudget = true, archived = false, startBalanceMinor = 0, startDate = day, loanTerms = null),
        )
        repeat(3) { owner.operations.create(OperationInput(day, OperationDetails.Expense(account, 100L + it, null, null), null, emptySet())) }
    }

    private suspend fun TestClient.operationIds() = operations.observeOperations(OperationFilter()).first().map { it.id }.toSet()

    @Test
    fun `WHEN server rejects push batches as too large EXPECT records sent one by one and member receives them`() = runBlocking {
        // Prepare
        ownerData()
        faults.pushStatus = { request -> if (request.records.size > 1) 413 else null }

        // Do
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")

        // Check
        val expected = owner.operationIds()
        val actual = member.operationIds()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server rejects even a single record as too large EXPECT server problem and records kept pending`() = runBlocking {
        // Prepare
        ownerData()
        faults.pushStatus = { 413 }

        // Do
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")

        // Check
        val status = owner.engine.status.value as SyncStatus.Connected
        val expected = SyncProblem.Server(413, ApiErrors.BATCH_TOO_LARGE) to true
        val actual = status.problem to (status.pending > 0)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server requires another protocol version EXPECT outdated status and token kept`() = runBlocking {
        // Prepare
        ownerData()
        faults.pullStatus = 426

        // Do
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")

        // Check
        val expected = SyncStatus.Outdated to true
        val actual = owner.engine.status.value to (owner.tokens.read() != null)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server accepts the protocol again after outdated EXPECT connected without problem`() = runBlocking {
        // Prepare
        ownerData()
        faults.pullStatus = 426
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        faults.pullStatus = null

        // Do
        val synced = owner.engine.sync()

        // Check
        val expected = true to true
        val actual = synced to owner.engine.status.value.let { it is SyncStatus.Connected && it.problem == null }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server requires another protocol version EXPECT update gate told once per refusal`() = runBlocking {
        // Prepare
        ownerData()
        faults.pullStatus = 426
        val expected = 1

        // Do
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        val actual = gate.outdatedCalls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN update gate blocks sync EXPECT cycle not run and local edits kept pending`() = runBlocking {
        // Prepare
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        ownerData()
        owner.engine.capture()
        gate.blocked = true
        val expected = false to true

        // Do
        val synced = owner.engine.sync()
        val actual = synced to ((owner.engine.status.value as SyncStatus.Connected).pending > 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server answers unauthorized to an action EXPECT device revoked and token cleared`() = runBlocking {
        // Prepare
        ownerData()
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        faults.inviteStatus = 401

        // Do
        assertFailsWith<SyncApiException> { owner.engine.createInvite() }

        // Check
        val expected = SyncStatus.Revoked to null
        val actual = owner.engine.status.value to owner.tokens.read()
        assertEquals(expected, actual)
    }
}

/** Stub over the real API: answers with the configured error status instead of calling the server. */
private class FaultySyncApi : SyncApi {
    lateinit var delegate: SyncApi
    var pushStatus: (PushRequest) -> Int? = { null }
    var pullStatus: Int? = null
    var inviteStatus: Int? = null

    private fun fail(status: Int): Nothing = throw SyncApiException(
        status,
        when (status) {
            413 -> ApiErrors.BATCH_TOO_LARGE
            426 -> ApiErrors.UNSUPPORTED_VERSION
            else -> ApiErrors.UNAUTHORIZED
        },
    )

    override suspend fun push(server: String, token: String, request: PushRequest): PushResponse {
        pushStatus(request)?.let(::fail)
        return delegate.push(server, token, request)
    }

    override suspend fun pull(server: String, token: String, after: Long, limit: Int): PullResponse {
        pullStatus?.let(::fail)
        return delegate.pull(server, token, after, limit)
    }

    override suspend fun createInvite(server: String, token: String): CreateInviteResponse {
        inviteStatus?.let(::fail)
        return delegate.createInvite(server, token)
    }

    override suspend fun createFamily(server: String, bootstrapSecret: String, request: CreateFamilyRequest) =
        delegate.createFamily(server, bootstrapSecret, request)

    override suspend fun join(server: String, request: JoinRequest) = delegate.join(server, request)
    override suspend fun family(server: String, token: String) = delegate.family(server, token)
    override suspend fun revokeDevice(server: String, token: String, deviceId: String) = delegate.revokeDevice(server, token, deviceId)
    override suspend fun rates(server: String, token: String, after: Long, limit: Int) = delegate.rates(server, token, after, limit)
    override suspend fun reportLink(server: String, token: String) = delegate.reportLink(server, token)
    override suspend fun approveReportLogin(server: String, token: String, request: ReportLoginApproveRequest) =
        delegate.approveReportLogin(server, token, request)
    override suspend fun inspectWebLogin(server: String, token: String, request: WebLoginCodeRequest) =
        delegate.inspectWebLogin(server, token, request)
    override suspend fun approveWebLogin(server: String, token: String, request: WebLoginCodeRequest) =
        delegate.approveWebLogin(server, token, request)
    override suspend fun inspectConnectorLogin(server: String, token: String, request: ConnectorLoginCodeRequest) =
        delegate.inspectConnectorLogin(server, token, request)
    override suspend fun approveConnectorLogin(server: String, token: String, request: ConnectorLoginCodeRequest) =
        delegate.approveConnectorLogin(server, token, request)
    override suspend fun startWebLogin(server: String, request: WebLoginStartRequest) = delegate.startWebLogin(server, request)
    override suspend fun webLoginStatus(server: String, id: String) = delegate.webLoginStatus(server, id)
    override suspend fun webSession(server: String) = delegate.webSession(server)
}

private class StubUpdateGate : UpdateGate {
    var blocked = false
    var outdatedCalls = 0

    override suspend fun blocksSync(): Boolean = blocked

    override fun onServerOutdated() {
        outdatedCalls++
    }
}
