package app.moneta.sync.client

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationInput
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.api.SyncNetworkException
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.client.web.InMemoryWebSessionStore
import app.moneta.sync.client.web.WebSessionStore
import app.moneta.sync.client.web.WebSessionTokenStore
import app.moneta.sync.client.web.WebSignInFlow
import app.moneta.sync.client.web.WebSignInNote
import app.moneta.sync.client.web.WebSignInProblem
import app.moneta.sync.client.web.WebTabLock
import app.moneta.sync.client.web.WebTabState
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.RejectReason
import app.moneta.sync.protocol.api.Rejection
import app.moneta.sync.protocol.api.WebLoginStartResponse
import app.moneta.sync.protocol.api.WebLoginStatusResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import java.io.IOException
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)

/** The web tab against a real server: code sign-in approved by the phone, first load, edits both ways, reload, leave, revocation. */
class WebTabTest {
    private val server = TestServer()
    private val start = System.currentTimeMillis()
    private val phone = TestClient("phone", start)
    private val store = InMemoryWebSessionStore()
    private val clients = mutableListOf(phone)
    // The flows run beside the test body: runBlocking would wait for them forever.
    private val flows = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @AfterTest
    fun tearDown() {
        flows.cancel()
        clients.forEach { it.close() }
        server.close()
    }

    // Devices held by the open pages of the browser, as Web Locks.
    private val held = Collections.synchronizedSet(mutableSetOf<String>())
    private val lock = WebTabLock { held.add(it) }

    private fun newTab(tabStore: WebSessionStore = store, wrapApi: (SyncApi) -> SyncApi = { it }): TestClient =
        TestClient("tab", start, wrapApi = wrapApi, tokens = WebSessionTokenStore(tabStore)).also { clients += it }

    private fun TestClient.flow(tabStore: WebSessionStore = store) =
        WebSignInFlow(api, engine, tabStore, lock, server.url, "Chrome · macOS", pollMillis = 20)

    private val jobs = mutableListOf<Job>()

    /** The pages close: their flows stop and their locks are free. */
    private fun closePages() {
        jobs.forEach { it.cancel() }
        held.clear()
    }

    private fun running(flow: WebSignInFlow): WebSignInFlow = flow.also { jobs += flows.launch { it.run() } }

    private suspend fun WebSignInFlow.awaitState(predicate: (WebTabState) -> Boolean): WebTabState =
        withTimeout(20_000) { state.first(predicate) }

    private suspend fun TestClient.account(name: String): AccountId =
        accounts.create(AccountInput(name, AccountType.CARD, AMD, inBudget = true, archived = false, startBalanceMinor = 0, startDate = day, loanTerms = null))

    private suspend fun TestClient.expense(account: AccountId, amount: Long, comment: String) =
        operations.create(OperationInput(day, OperationDetails.Expense(account, amount, null, null), comment, emptySet()))

    private suspend fun TestClient.comments(): List<String?> =
        operations.observeOperations(OperationFilter()).first().map { it.comment }.sortedBy { it }

    private suspend fun phoneFamily() {
        val card = phone.account("Card")
        phone.expense(card, 1_000, "lunch")
        phone.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")
    }

    /** The code the tab shows, approved on the phone; returns once the tab is ready. */
    private suspend fun approveOnPhone(flow: WebSignInFlow) {
        val code = (flow.awaitState { it is WebTabState.SignIn && it.code != null } as WebTabState.SignIn).code!!
        SyncWebSignIn(phone.engine).approve(code)
        flow.awaitState { it == WebTabState.Ready }
    }

    @Test
    fun `WHEN the phone approves the tab code EXPECT the tab has the family data`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val tab = newTab()
        val flow = running(tab.flow())

        // Do
        approveOnPhone(flow)

        // Check
        val device = tab.engine.family.value?.devices?.single { it.id == store.load()?.session?.deviceId }
        assertEquals(Triple(listOf<String?>("lunch"), "Chrome · macOS", "web"), Triple(tab.comments(), device?.name, device?.kind))
    }

    @Test
    fun `WHEN the tab and the phone edit EXPECT each edit reaches the other`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val tab = newTab()
        approveOnPhone(running(tab.flow()))
        val card = tab.accounts.observeAccounts().first().single().id

        // Do
        tab.expense(card, 2_000, "from the tab")
        tab.engine.sync()
        phone.engine.sync()
        phone.expense(card, 3_000, "from the phone")
        phone.engine.sync()
        tab.engine.sync()

        // Check
        val expected = listOf<String?>("from the phone", "from the tab", "lunch")
        assertEquals(expected to expected, tab.comments() to phone.comments())
    }

    @Test
    fun `WHEN the tab edits EXPECT unsent changes until the sync`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val tab = newTab()
        approveOnPhone(running(tab.flow()))
        val card = tab.accounts.observeAccounts().first().single().id

        // Do
        tab.expense(card, 2_000, "from the tab")
        val beforeSync = tab.engine.hasUnsentChanges()
        tab.engine.sync()
        val afterSync = tab.engine.hasUnsentChanges()

        // Check
        assertEquals(true to false, beforeSync to afterSync)
    }

    @Test
    fun `WHEN the page reloads with the stored session EXPECT the family again without a code`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val first = newTab()
        approveOnPhone(running(first.flow()))
        val deviceId = store.load()?.session?.deviceId
        closePages()

        // Do
        val reloaded = newTab()
        val flow = running(reloaded.flow())
        flow.awaitState { it == WebTabState.Ready }

        // Check
        assertEquals(listOf<String?>("lunch") to deviceId, reloaded.comments() to (reloaded.engine.status.value as SyncStatus.Connected).deviceId)
    }

    @Test
    fun `WHEN the tab is duplicated EXPECT the copy asks for a new code with the duplicate note and drops the session`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        approveOnPhone(running(newTab().flow()))
        val copy = InMemoryWebSessionStore(store.load())
        val duplicate = newTab(copy)

        // Do
        val state = running(duplicate.flow(copy)).awaitState { it is WebTabState.SignIn && it.code != null }

        // Check
        val expected = listOf<Any?>(WebSignInNote.Duplicate, null, emptyList<String?>())
        assertEquals(expected, listOf((state as WebTabState.SignIn).note, copy.load(), duplicate.comments()))
    }

    @Test
    fun `WHEN the duplicated tab signs in with its code EXPECT its own device and the original tab keeps syncing`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val original = newTab()
        approveOnPhone(running(original.flow()))
        val originalDevice = store.load()!!.session.deviceId
        val copy = InMemoryWebSessionStore(store.load())
        val duplicate = newTab(copy)
        approveOnPhone(running(duplicate.flow(copy)))
        val card = original.accounts.observeAccounts().first().single().id

        // Do
        original.expense(card, 2_000, "from the original")
        val synced = original.engine.sync()
        duplicate.engine.sync()

        // Check
        val copyDevice = copy.load()?.session?.deviceId
        val ownDevice = copyDevice != null && copyDevice != originalDevice
        val expected = listOf<Any?>(true, true, listOf<String?>("from the original", "lunch"))
        assertEquals(expected, listOf(ownDevice, synced, duplicate.comments()))
    }

    @Test
    fun `WHEN the first load pulls several pages EXPECT the running total after each page`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        approveOnPhone(running(newTab().flow()))
        val session = store.load()!!
        val pages = mutableListOf<Int>()
        var firstLoadDone = false
        val reloaded = newTab { api ->
            object : SyncApi by api {
                override suspend fun pull(server: String, token: String, after: Long, limit: Int) =
                    api.pull(server, token, after, 2).also {
                        if (!firstLoadDone) pages += it.records.size
                        if (!it.hasMore) firstLoadDone = true
                    }
            }
        }
        val counts = mutableListOf<Int>()

        // Do
        reloaded.engine.signIn(session.server, session.session) { counts += it }

        // Check
        assertEquals(pages.runningReduce(Int::plus) to true, counts to (pages.size > 1))
    }

    @Test
    fun `WHEN the first load fails EXPECT the problem and the family after retry`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        var offline = true
        val tab = newTab { api ->
            object : SyncApi by api {
                override suspend fun pull(server: String, token: String, after: Long, limit: Int): PullResponse {
                    if (offline) throw SyncNetworkException(IOException("offline"))
                    return api.pull(server, token, after, limit)
                }
            }
        }
        val flow = running(tab.flow())
        val code = (flow.awaitState { it is WebTabState.SignIn && it.code != null } as WebTabState.SignIn).code!!
        SyncWebSignIn(phone.engine).approve(code)
        val failed = flow.awaitState { it is WebTabState.Loading && it.problem != null }

        // Do
        offline = false
        flow.retry()
        flow.awaitState { it == WebTabState.Ready }

        // Check
        assertEquals(WebTabState.Loading(0, WebSignInProblem.Offline) to listOf<String?>("lunch"), failed to tab.comments())
    }

    @Test
    fun `WHEN the page reloads with a revoked session EXPECT the sign-in with the revoked note`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        approveOnPhone(running(newTab().flow()))
        closePages()
        phone.engine.revokeDevice(store.load()!!.session.deviceId)
        val reloaded = newTab()

        // Do
        val state = running(reloaded.flow()).awaitState { it is WebTabState.SignIn && it.note == WebSignInNote.Revoked }

        // Check
        assertEquals(listOf<Any?>(WebSignInNote.Revoked, null, emptyList<String?>()), listOf((state as WebTabState.SignIn).note, store.load(), reloaded.comments()))
    }

    @Test
    fun `WHEN the tab signs in again after leaving EXPECT the family data`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val tab = newTab()
        val flow = running(tab.flow())
        approveOnPhone(flow)
        tab.engine.leave()

        // Do
        approveOnPhone(flow)

        // Check
        assertEquals(listOf<String?>("lunch"), tab.comments())
    }

    @Test
    fun `WHEN the tab signs out EXPECT the sign-in again, no data and a dead token`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val tab = newTab()
        val flow = running(tab.flow())
        approveOnPhone(flow)
        val token = store.load()!!.session.token

        // Do
        tab.engine.leave()
        val state = flow.awaitState { it is WebTabState.SignIn }

        // Check
        val tokenStatus = (runCatching { tab.api.family(server.url, token) }.exceptionOrNull() as? SyncApiException)?.status
        val expected = listOf<Any?>(WebTabState.SignIn(code = null), null, emptyList<String?>(), 401)
        assertEquals(expected, listOf(state, store.load(), tab.comments(), tokenStatus))
    }

    @Test
    fun `WHEN the phone revokes the tab EXPECT the sign-in with the revoked note and no data`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val tab = newTab()
        val flow = running(tab.flow())
        approveOnPhone(flow)
        val tabDevice = store.load()!!.session.deviceId

        // Do
        phone.engine.revokeDevice(tabDevice)
        tab.engine.sync()
        val state = flow.awaitState { it is WebTabState.SignIn && it.note == WebSignInNote.Revoked }

        // Check
        assertEquals(listOf<Any?>(WebSignInNote.Revoked, null, emptyList<String?>()), listOf((state as WebTabState.SignIn).note, store.load(), tab.comments()))
    }

    @Test
    fun `WHEN the code expires EXPECT expired and a new code on retry`() = runBlocking<Unit> {
        // Prepare
        var expire = true
        val tab = newTab { api ->
            object : SyncApi by api {
                override suspend fun webLoginStatus(server: String, id: String): WebLoginStatusResponse {
                    if (expire) throw SyncApiException(404, ApiErrors.NOT_FOUND)
                    return api.webLoginStatus(server, id)
                }
            }
        }
        val flow = running(tab.flow())
        val expired = flow.awaitState { it is WebTabState.SignIn && it.problem == WebSignInProblem.Expired }

        // Do
        expire = false
        flow.retry()
        val renewed = flow.awaitState { it is WebTabState.SignIn && it.code != null }

        // Check
        assertEquals(WebTabState.SignIn(code = null, problem = WebSignInProblem.Expired), expired)
        assertIs<WebTabState.SignIn>(renewed)
    }

    @Test
    fun `WHEN the server is newer EXPECT reload the page`() = runBlocking<Unit> {
        // Prepare
        val tab = newTab { api ->
            object : SyncApi by api {
                override suspend fun startWebLogin(server: String, request: app.moneta.sync.protocol.api.WebLoginStartRequest) =
                    throw SyncApiException(426, ApiErrors.UNSUPPORTED_VERSION)
            }
        }
        val flow = tab.flow()

        // Do
        withTimeout(20_000) { flow.run() }

        // Check
        assertEquals(WebTabState.Outdated, flow.state.value)
    }

    @Test
    fun `WHEN the server turns newer while the code waits EXPECT reload the page`() = runBlocking<Unit> {
        // Prepare
        val tab = newTab { api ->
            object : SyncApi by api {
                override suspend fun webLoginStatus(server: String, id: String) =
                    throw SyncApiException(426, ApiErrors.UNSUPPORTED_VERSION)
            }
        }
        val flow = tab.flow()

        // Do
        withTimeout(20_000) { flow.run() }

        // Check
        assertEquals(WebTabState.Outdated, flow.state.value)
    }

    @Test
    fun `WHEN the tab shows a code EXPECT the expiry the server gave with it`() = runBlocking<Unit> {
        // Prepare
        var started: WebLoginStartResponse? = null
        val tab = newTab { api ->
            object : SyncApi by api {
                override suspend fun startWebLogin(server: String, request: app.moneta.sync.protocol.api.WebLoginStartRequest) =
                    api.startWebLogin(server, request).also { started = it }
            }
        }

        // Do
        val actual = running(tab.flow()).awaitState { it is WebTabState.SignIn && it.code != null }

        // Check
        val expected = WebTabState.SignIn(code = started?.code, expiresAt = started?.expiresAt)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN polling the code fails EXPECT its expiry kept with either problem`() = runBlocking<Unit> {
        // Prepare
        var started: WebLoginStartResponse? = null
        var failure: Exception = SyncNetworkException(IOException("offline"))
        val tab = newTab { api ->
            object : SyncApi by api {
                override suspend fun startWebLogin(server: String, request: app.moneta.sync.protocol.api.WebLoginStartRequest) =
                    api.startWebLogin(server, request).also { started = it }

                override suspend fun webLoginStatus(server: String, id: String): WebLoginStatusResponse = throw failure
            }
        }
        val flow = running(tab.flow())

        // Do
        val offline = flow.awaitState { it is WebTabState.SignIn && it.problem == WebSignInProblem.Offline }
        failure = SyncApiException(500, "internal")
        val serverError = flow.awaitState { it is WebTabState.SignIn && it.problem == WebSignInProblem.ServerError }

        // Check
        val expected = listOf(WebSignInProblem.Offline, WebSignInProblem.ServerError)
            .map { WebTabState.SignIn(started?.code, it, expiresAt = started?.expiresAt) }
        assertEquals(expected, listOf(offline, serverError))
    }

    @Test
    fun `WHEN the server rejected the only edit EXPECT closing loses it with nothing unsent`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val tab = newTab { api ->
            object : SyncApi by api {
                override suspend fun push(server: String, token: String, request: PushRequest): PushResponse =
                    api.push(server, token, request.copy(records = emptyList())).copy(
                        rejected = request.records.map { Rejection(it.type, it.id, RejectReason.INVALID_VALUE) },
                    )
            }
        }
        approveOnPhone(running(tab.flow()))
        val card = tab.accounts.observeAccounts().first().single().id
        tab.expense(card, 2_000, "from the tab")
        tab.engine.sync()

        // Do
        val actual = tab.engine.hasUnsentChanges() to tab.engine.closingLosesChanges()

        // Check
        val expected = false to true
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the edit is sent EXPECT closing loses it only before that`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val tab = newTab()
        approveOnPhone(running(tab.flow()))
        val card = tab.accounts.observeAccounts().first().single().id

        // Do
        tab.expense(card, 2_000, "from the tab")
        val beforeSync = tab.engine.closingLosesChanges()
        tab.engine.sync()
        val afterSync = tab.engine.closingLosesChanges()

        // Check
        val expected = true to false
        assertEquals(expected, beforeSync to afterSync)
    }

    @Test
    fun `WHEN edits are made outside a family EXPECT closing loses nothing`() = runBlocking<Unit> {
        // Prepare
        val card = phone.account("Card")
        phone.expense(card, 1_000, "lunch")
        val id = phone.operations.observeOperations(OperationFilter()).first().single().id.value.toString()
        phone.database.syncQueries.insertOutbox("OPERATION", id, "{}", rejected = 1)

        // Do
        val actual = phone.engine.closingLosesChanges()

        // Check
        val expected = false
        assertEquals(expected, actual)
    }
}
