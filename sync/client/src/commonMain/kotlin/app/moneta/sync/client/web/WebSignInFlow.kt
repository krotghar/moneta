package app.moneta.sync.client.web

import app.moneta.core.model.common.webLoginLink
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.api.SyncNetworkException
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.client.engine.SyncProblem
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.WebLoginStartRequest
import app.moneta.sync.protocol.api.WebLoginStatusResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull

/** What the web tab shows. */
sealed interface WebTabState {
    data object Starting : WebTabState

    /** The code to enter on the phone ([code] `null` while it is being requested or after [problem]); [note] — why again; [link] — for the QR. */
    data class SignIn(
        val code: String?,
        val problem: WebSignInProblem? = null,
        val note: WebSignInNote? = null,
        val link: String? = null,
    ) : WebTabState

    /** The first load: [received] records so far; [problem] — stopped, waits for [WebSignInFlow.retry]. */
    data class Loading(val received: Int, val problem: WebSignInProblem? = null) : WebTabState

    data object Ready : WebTabState

    /** The server speaks a newer protocol (426): only a page reload helps. */
    data object Outdated : WebTabState

    /** Something broke outside the network (storage, database): only a page reload helps. */
    data object Failed : WebTabState
}

enum class WebSignInNote { Revoked }

/** [Local] — only after the first load: the records came but could not be written. */
enum class WebSignInProblem { Offline, ServerError, Local }

/**
 * The life of a web tab: the sign-in the browser keeps or, without one, a code approved on the phone; the first load of the
 * family into the in-memory database; the app; and back when the browser is signed out, here, in another tab or from the phone.
 */
class WebSignInFlow(
    private val api: SyncApi,
    private val engine: SyncEngine,
    private val store: WebSessionStore,
    private val tabs: BrowserTabs,
    private val server: String,
    private val deviceName: String,
    private val pollMillis: Long = 2_000L,
    private val retryMillis: Long = 5_000L,
) {
    private val _state = MutableStateFlow<WebTabState>(WebTabState.Starting)
    val state: StateFlow<WebTabState> = _state.asStateFlow()

    private val actions = Channel<Unit>(Channel.CONFLATED)

    /** «Повторить». */
    fun retry() {
        actions.trySend(Unit)
    }

    /** Suspends while the page is open; returns only when the page has to be reloaded. */
    suspend fun run() {
        try {
            loop()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _state.value = WebTabState.Failed
            throw e
        }
    }

    /** The word of the other tabs that this one has acted on. */
    private var seenChanges = 0

    private suspend fun loop() {
        while (true) {
            seenChanges = tabs.changes.value
            val session = when (val kept = keptSession()) {
                is Kept.Session -> kept.session
                is Kept.None -> signIn(kept.note)
                Kept.Outdated -> null
            } ?: return outdated()
            val stored = StoredWebSession(server, session)
            store.save(stored)
            when (load(stored)) {
                Load.Outdated -> return outdated()
                Load.SignedOut -> Unit
                Load.Ok -> {
                    _state.value = WebTabState.Ready
                    if (awaitEnd(session.deviceId) is SyncStatus.Outdated) return outdated()
                }
            }
            engine.signOut()
            tabs.announce()
            _state.value = WebTabState.Starting
        }
    }

    private fun outdated() {
        _state.value = WebTabState.Outdated
    }

    private suspend fun awaitEnd(deviceId: String): SyncStatus = merge(
        engine.status,
        tabs.changes.filter { it != seenChanges }.mapNotNull { SyncStatus.NotConnected.takeUnless { isSignedIn(deviceId) } },
    ).first { it is SyncStatus.Revoked || it is SyncStatus.NotConnected || it is SyncStatus.Outdated }

    /** Whether the browser still keeps the sign-in of this tab; no answer changes nothing. */
    private suspend fun isSignedIn(deviceId: String): Boolean = try {
        api.webSession(server).deviceId == deviceId
    } catch (e: SyncApiException) {
        e.status != 401
    } catch (_: SyncNetworkException) {
        true
    }

    private suspend fun keptSession(waiting: (WebSignInProblem) -> WebTabState = { WebTabState.Loading(0, it) }): Kept {
        while (true) {
            val problem = try {
                return Kept.Session(api.webSession(server))
            } catch (e: SyncApiException) {
                when (e.status) {
                    401 -> return Kept.None(WebSignInNote.Revoked.takeIf { e.error == ApiErrors.DEVICE_REVOKED })
                    // A server up to 1.3.3 keeps no sign-ins: a code for every page.
                    404 -> return Kept.None(null)
                    426 -> return Kept.Outdated
                    else -> WebSignInProblem.ServerError
                }
            } catch (_: SyncNetworkException) {
                WebSignInProblem.Offline
            }
            waitForRetry(waiting(problem))
        }
    }

    /**
     * `null` — the server is outdated for this page. An expired code gives way to a new one by itself. A sign-in made in
     * another tab is taken over, never signed in over: that would throw the other tab out with its unsent edits.
     */
    private suspend fun signIn(note: WebSignInNote?): SessionResponse? {
        _state.value = WebTabState.SignIn(code = null, note = note)
        var renewed = false
        while (true) {
            if (renewed) {
                when (val kept = keptSession { WebTabState.SignIn(null, it, note) }) {
                    is Kept.Session -> return kept.session
                    is Kept.None -> Unit
                    Kept.Outdated -> return null
                }
            }
            renewed = true
            val start = try {
                api.startWebLogin(server, WebLoginStartRequest(deviceName, remember = true))
            } catch (e: SyncApiException) {
                if (e.status == 426) return null
                waitForRetry(WebTabState.SignIn(null, WebSignInProblem.ServerError, note))
                continue
            } catch (_: SyncNetworkException) {
                waitForRetry(WebTabState.SignIn(null, WebSignInProblem.Offline, note))
                continue
            }
            val shown = WebTabState.SignIn(start.code, note = note, link = webLoginLink(start.site, start.code))
            _state.value = shown
            while (true) {
                withTimeoutOrNull(pollMillis) { tabs.changes.first { it != seenChanges } }
                try {
                    val changes = tabs.changes.value
                    if (changes != seenChanges) {
                        signedInElsewhere()?.let { return it }
                        seenChanges = changes
                    }
                    val status = api.webLoginStatus(server, start.id)
                    val session = status.session
                    if (status.status == WebLoginStatusResponse.APPROVED && session != null) return session.also { tabs.announce() }
                    _state.value = shown
                } catch (e: SyncApiException) {
                    when (e.status) {
                        404 -> break
                        426 -> return null
                        else -> _state.value = shown.copy(problem = WebSignInProblem.ServerError)
                    }
                } catch (_: SyncNetworkException) {
                    _state.value = shown.copy(problem = WebSignInProblem.Offline)
                }
                if (tabs.changes.value != seenChanges) delay(pollMillis)
            }
        }
    }

    /** `null` — the browser keeps no sign-in; throws when the server did not say. */
    private suspend fun signedInElsewhere(): SessionResponse? = try {
        api.webSession(server)
    } catch (e: SyncApiException) {
        if (e.status == 401 || e.status == 404) null else throw e
    }

    private suspend fun load(stored: StoredWebSession): Load {
        while (true) {
            _state.value = WebTabState.Loading(0)
            var received = 0
            val result = engine.signIn(stored.server, stored.session) {
                received = it
                _state.value = WebTabState.Loading(it)
            }
            if (result.ok) return Load.Ok
            when (val status = engine.status.value) {
                SyncStatus.Outdated -> return Load.Outdated
                SyncStatus.Revoked, SyncStatus.NotConnected -> return Load.SignedOut
                is SyncStatus.Connected -> waitForRetry(WebTabState.Loading(received, status.problem.forLoading()))
            }
        }
    }

    /** Until «Повторить»; a problem that may pass by itself is not left waiting for the click. */
    private suspend fun waitForRetry(state: WebTabState) {
        actions.tryReceive()
        _state.value = state
        if ((state as? WebTabState.Loading)?.problem == WebSignInProblem.Local) {
            actions.receive()
        } else {
            withTimeoutOrNull(retryMillis) { actions.receive() }
        }
    }

    private fun SyncProblem?.forLoading(): WebSignInProblem = when (this) {
        is SyncProblem.Network -> WebSignInProblem.Offline
        is SyncProblem.Server -> WebSignInProblem.ServerError
        else -> WebSignInProblem.Local
    }

    private enum class Load { Ok, SignedOut, Outdated }

    /** What the browser keeps from before. */
    private sealed interface Kept {
        data class Session(val session: SessionResponse) : Kept

        data class None(val note: WebSignInNote?) : Kept

        data object Outdated : Kept
    }
}
