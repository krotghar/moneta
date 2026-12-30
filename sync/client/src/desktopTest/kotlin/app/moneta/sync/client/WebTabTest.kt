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
import app.moneta.sync.client.store.SyncLocal
import app.moneta.sync.client.web.BrowserTabs
import app.moneta.sync.client.web.StoredWebSession
import app.moneta.sync.client.web.WebSessionStore
import app.moneta.sync.client.web.WebSessionTokenStore
import app.moneta.sync.client.web.WebSignInFlow
import app.moneta.sync.client.web.WebSignInNote
import app.moneta.sync.client.web.WebSignInProblem
import app.moneta.sync.client.web.WebTabState
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.DeviceDto
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.WebLoginStartRequest
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.RejectReason
import app.moneta.sync.protocol.api.Rejection
import app.moneta.sync.protocol.api.WebLoginStatusResponse
import io.ktor.client.plugins.cookies.AcceptAllCookiesStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)

/** The web tab against a real server: code sign-in approved by the phone, first load, edits both ways, reload, leave, revocation. */
class WebTabTest {
    private val server = TestServer()
    private val start = System.currentTimeMillis()
    private val phone = TestClient("phone", start)
    private val clients = mutableListOf(phone)
    // The flows run beside the test body: runBlocking would wait for them forever.
    private val flows = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @AfterTest
    fun tearDown() {
        flows.cancel()
        clients.forEach { it.close() }
        server.close()
    }

    /** One browser: the cookies its tabs share and the messages between them. */
    private class Browser {
        val cookies = AcceptAllCookiesStorage()
        val tabs = mutableListOf<Tab>()

        inner class Tab : BrowserTabs {
            lateinit var client: TestClient
            val store = WebSessionStore()
            override val changes = MutableStateFlow(0)

            override fun announce() = tabs.filter { it !== this }.forEach { it.changes.update { n -> n + 1 } }

            override suspend fun unsentElsewhere(): Long = tabs.filter { it !== this }.sumOf { it.client.engine.changesOnlyHere() }
        }
    }

    private val browser = Browser()

    private fun newTab(of: Browser = browser, wrapApi: (SyncApi) -> SyncApi = { it }): TestClient {
        val tab = of.Tab()
        return TestClient("tab", start, wrapApi = wrapApi, tokens = WebSessionTokenStore(tab.store), cookies = of.cookies).also {
            tab.client = it
            of.tabs += tab
            clients += it
        }
    }

    private fun tabOf(client: TestClient, of: Browser = browser) = of.tabs.single { it.client === client }

    private fun TestClient.flow(of: Browser = browser): WebSignInFlow {
        val tab = tabOf(this, of)
        return WebSignInFlow(api, engine, tab.store, tab, server.url, "Chrome · macOS", pollMillis = 20, retryMillis = 100)
    }

    private val TestClient.deviceId: String get() = (engine.status.value as SyncStatus.Connected).deviceId

    private val jobs = mutableListOf<Job>()

    /** The browser is closed: its pages stop, the cookies stay. */
    private fun closePages() {
        jobs.forEach { it.cancel() }
        browser.tabs.clear()
    }

    private fun running(flow: WebSignInFlow): WebSignInFlow = flow.also { jobs += flows.launch { it.run() } }

    private suspend fun WebSignInFlow.awaitState(predicate: (WebTabState) -> Boolean): WebTabState =
        withTimeout(20_000) { state.first(predicate) }

    private fun DeviceDto.isCurrentOf(tab: TestClient) = id == tab.deviceId

    private fun TestClient.lastHlc(): String = checkNotNull(SyncLocal(database.syncQueries).lastHlc)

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
        val device = tab.engine.family.value?.devices?.single { it.isCurrentOf(tab) }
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
    fun `WHEN the server is newer EXPECT reload the page`() = runBlocking<Unit> {
        // Prepare
        val tab = newTab { api ->
            object : SyncApi by api {
                override suspend fun startWebLogin(server: String, request: WebLoginStartRequest) =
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

    @Test
    fun `WHEN the browser is opened again EXPECT the family without a code, on the same device`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val first = newTab()
        approveOnPhone(running(first.flow()))
        val device = first.deviceId
        closePages()
        val reopened = newTab()

        // Do
        running(reopened.flow()).awaitState { it == WebTabState.Ready }

        // Check
        assertEquals(listOf<String?>("lunch") to device, reopened.comments() to reopened.deviceId)
    }

    @Test
    fun `WHEN two tabs edit EXPECT one device, all edits in both and different clock nodes`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val first = newTab()
        approveOnPhone(running(first.flow()))
        val second = newTab()
        running(second.flow()).awaitState { it == WebTabState.Ready }
        val card = first.accounts.observeAccounts().first().single().id

        // Do
        first.expense(card, 2_000, "first tab")
        second.expense(card, 3_000, "second tab")
        val nodes = listOf(first, second).map { tab ->
            tab.engine.capture()
            Hlc.parse(tab.lastHlc()).node
        }
        listOf(first, second, first, phone).forEach { it.engine.sync() }

        // Check
        val all = listOf<String?>("first tab", "lunch", "second tab")
        val webDevices = phone.engine.family.value?.devices?.count { it.kind == "web" }
        assertEquals(listOf<Any?>(all, all, all, 1, 2), listOf(first.comments(), second.comments(), phone.comments(), webDevices, nodes.toSet().size))
    }

    @Test
    fun `WHEN two tabs change one operation in the same millisecond EXPECT the same result everywhere`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val first = newTab()
        approveOnPhone(running(first.flow()))
        val second = newTab()
        running(second.flow()).awaitState { it == WebTabState.Ready }
        listOf(first, second).forEachIndexed { i, tab ->
            tab.clock.millis = start + 60_000
            val operation = tab.operations.observeOperations(OperationFilter()).first().single()
            tab.operations.update(operation.id, OperationInput(day, operation.details, "tab $i", emptySet()))
        }

        // Do
        listOf(first, second, first, phone).forEach { it.engine.sync() }

        // Check
        val results = listOf(first, second, phone).map { it.comments() }
        assertEquals(1 to true, results.toSet().size to (results.first().single() in setOf("tab 0", "tab 1")))
    }

    @Test
    fun `WHEN one tab closes with nothing unsent EXPECT the other goes on`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val first = newTab()
        approveOnPhone(running(first.flow()))
        val second = newTab()
        running(second.flow()).awaitState { it == WebTabState.Ready }
        val card = second.accounts.observeAccounts().first().single().id
        jobs.first().cancel()

        // Do
        second.expense(card, 3_000, "second tab")
        val sent = second.engine.sync()

        // Check
        assertEquals(true to false, sent to second.engine.closingLosesChanges())
    }

    @Test
    fun `WHEN a tab signs out EXPECT every tab at the sign-in without a note or data and the device gone`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val first = newTab()
        val firstFlow = running(first.flow())
        approveOnPhone(firstFlow)
        val second = newTab()
        val secondFlow = running(second.flow())
        secondFlow.awaitState { it == WebTabState.Ready }
        val device = first.deviceId

        // Do
        first.engine.leave()
        val states = listOf(firstFlow, secondFlow).map { flow -> (flow.awaitState { it is WebTabState.SignIn && it.code != null } as WebTabState.SignIn).note }

        // Check
        phone.engine.refreshFamily()
        val revoked = phone.engine.family.value?.devices?.single { it.id == device }?.revokedAt != null
        val none = emptyList<String?>()
        assertEquals(listOf<Any?>(listOf(null, null), none, none, true), listOf(states, first.comments(), second.comments(), revoked))
    }

    @Test
    fun `WHEN the other tab has unsent edits EXPECT they are counted before signing out`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val first = newTab()
        approveOnPhone(running(first.flow()))
        val second = newTab()
        running(second.flow()).awaitState { it == WebTabState.Ready }
        second.expense(second.accounts.observeAccounts().first().single().id, 3_000, "offline")

        // Do
        val unsent = tabOf(first).unsentElsewhere()

        // Check
        assertEquals(true, unsent > 0)
    }

    @Test
    fun `WHEN the phone revokes the browser EXPECT the revoked note in the open tab and after reopening`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val tab = newTab()
        val flow = running(tab.flow())
        approveOnPhone(flow)
        phone.engine.revokeDevice(tab.deviceId)

        // Do
        tab.engine.sync()
        val open = flow.awaitState { it is WebTabState.SignIn } as WebTabState.SignIn
        closePages()
        val reopened = running(newTab().flow()).awaitState { it is WebTabState.SignIn } as WebTabState.SignIn

        // Check
        val expected = listOf<Any?>(WebSignInNote.Revoked, WebSignInNote.Revoked, emptyList<String?>())
        assertEquals(expected, listOf(open.note, reopened.note, tab.comments()))
    }

    @Test
    fun `WHEN one tab signs in EXPECT the other waiting with a code opens too`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val first = newTab()
        val firstFlow = running(first.flow())
        val second = newTab()
        val secondFlow = running(second.flow())
        secondFlow.awaitState { it is WebTabState.SignIn && it.code != null }

        // Do
        approveOnPhone(firstFlow)
        secondFlow.awaitState { it == WebTabState.Ready }

        // Check
        assertEquals(first.deviceId, second.deviceId)
    }

    @Test
    fun `WHEN the network blinks as another tab signs in EXPECT the same device, not a second sign-in over it`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val first = newTab()
        val firstFlow = running(first.flow())
        var asked = 0
        val second = newTab { api ->
            object : SyncApi by api {
                override suspend fun webSession(server: String): SessionResponse =
                    if (++asked == 2) throw SyncNetworkException(IOException("blink")) else api.webSession(server)
            }
        }
        val secondFlow = running(second.flow())
        val code = (secondFlow.awaitState { it is WebTabState.SignIn && it.code != null } as WebTabState.SignIn).code!!

        // Do
        approveOnPhone(firstFlow)
        SyncWebSignIn(phone.engine).approve(code)
        secondFlow.awaitState { it == WebTabState.Ready }

        // Check
        assertEquals(listOf<Any?>(first.deviceId, true, WebTabState.Ready), listOf(second.deviceId, first.engine.sync(), firstFlow.state.value))
    }

    @Test
    fun `WHEN the code expires after another tab signed in unheard EXPECT its sign-in taken over`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        var expired = false
        val waiting = newTab { api ->
            object : SyncApi by api {
                override suspend fun webLoginStatus(server: String, id: String): WebLoginStatusResponse =
                    if (expired) throw SyncApiException(404, ApiErrors.NOT_FOUND) else api.webLoginStatus(server, id)
            }
        }
        val waitingFlow = running(waiting.flow())
        waitingFlow.awaitState { it is WebTabState.SignIn && it.code != null }
        val deaf = browser.tabs.toList()
        browser.tabs.clear()
        val other = newTab()
        approveOnPhone(running(other.flow()))
        browser.tabs += deaf

        // Do
        expired = true
        waitingFlow.awaitState { it == WebTabState.Ready }

        // Check
        assertEquals(other.deviceId, waiting.deviceId)
    }

    @Test
    fun `WHEN the browser signs in again as another member EXPECT a tab of the old sign-in does not send its edits`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val old = newTab()
        approveOnPhone(running(old.flow()))
        jobs.forEach { it.cancel() }
        val card = old.accounts.observeAccounts().first().single().id
        old.expense(card, 2_000, "old sign-in")
        val start = old.api.startWebLogin(server.url, WebLoginStartRequest("Chrome · macOS", remember = true))
        SyncWebSignIn(phone.engine).approve(start.code)
        old.api.webLoginStatus(server.url, start.id)

        // Do
        old.engine.sync()

        // Check
        phone.engine.sync()
        assertEquals(SyncStatus.Revoked to listOf<String?>("lunch"), old.engine.status.value to phone.comments())
    }

    @Test
    fun `WHEN the code expires EXPECT a new one by itself`() = runBlocking<Unit> {
        // Prepare
        var expired = false
        val tab = newTab { api ->
            object : SyncApi by api {
                override suspend fun webLoginStatus(server: String, id: String): WebLoginStatusResponse {
                    if (!expired) {
                        expired = true
                        throw SyncApiException(404, ApiErrors.NOT_FOUND)
                    }
                    return api.webLoginStatus(server, id)
                }
            }
        }
        val flow = running(tab.flow())
        val first = (flow.awaitState { it is WebTabState.SignIn && it.code != null } as WebTabState.SignIn).code

        // Do
        val renewed = flow.awaitState { it is WebTabState.SignIn && it.code != first } as WebTabState.SignIn

        // Check
        assertEquals(true to null, (renewed.code != null) to renewed.problem)
    }

    @Test
    fun `WHEN the server is unreachable at the start EXPECT the tab opens by itself later`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        approveOnPhone(running(newTab().flow()))
        closePages()
        var offline = true
        val tab = newTab { api ->
            object : SyncApi by api {
                override suspend fun webSession(server: String): SessionResponse =
                    if (offline) throw SyncNetworkException(IOException("offline")) else api.webSession(server)
            }
        }
        val flow = running(tab.flow())
        val waiting = flow.awaitState { it is WebTabState.Loading }

        // Do
        offline = false
        flow.awaitState { it == WebTabState.Ready }

        // Check
        assertEquals(WebTabState.Loading(0, WebSignInProblem.Offline) to listOf<String?>("lunch"), waiting to tab.comments())
    }

    @Test
    fun `WHEN the server does not remember browsers EXPECT a code for the page`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val tab = newTab { api ->
            object : SyncApi by api {
                override suspend fun webSession(server: String): SessionResponse = throw SyncApiException(404, null)

                override suspend fun startWebLogin(server: String, request: WebLoginStartRequest) =
                    api.startWebLogin(server, request.copy(remember = false))
            }
        }

        // Do
        approveOnPhone(running(tab.flow()))

        // Check
        assertEquals(listOf<String?>("lunch"), tab.comments())
    }

    @Test
    fun `WHEN the page gets its sign-in EXPECT no secret in it`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        val tab = newTab()

        // Do
        approveOnPhone(running(tab.flow()))

        // Check
        assertEquals("web:" + tab.deviceId, tabOf(tab).store.load()?.session?.token)
    }

    @Test
    fun `WHEN the first load pulls several pages EXPECT the running total after each page`() = runBlocking<Unit> {
        // Prepare
        phoneFamily()
        approveOnPhone(running(newTab().flow()))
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
        val session = reloaded.api.webSession(server.url)
        tabOf(reloaded).store.save(StoredWebSession(server.url, session))
        val counts = mutableListOf<Int>()

        // Do
        reloaded.engine.signIn(server.url, session) { counts += it }

        // Check
        assertEquals(pages.runningReduce(Int::plus) to true, counts to (pages.size > 1))
    }
}
