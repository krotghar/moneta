package app.moneta.sync.client.web

import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.api.SyncNetworkException
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.client.engine.SyncProblem
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.protocol.api.WebLoginStartRequest
import app.moneta.sync.protocol.api.WebLoginStatusResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/** What the web tab shows. */
sealed interface WebTabState {
    data object Starting : WebTabState

    /**
     * The code to enter on the phone ([code] `null` while it is being requested or after [problem]); [note] — why again;
     * [expiresAt] — until when the code works, epoch milliseconds by the server clock.
     */
    data class SignIn(
        val code: String?,
        val problem: WebSignInProblem? = null,
        val note: WebSignInNote? = null,
        val expiresAt: Long? = null,
    ) : WebTabState

    /** The first load: [received] records so far; [problem] — stopped, waits for [WebSignInFlow.retry]. */
    data class Loading(val received: Int, val problem: WebSignInProblem? = null) : WebTabState

    data object Ready : WebTabState

    /** The server speaks a newer protocol (426): only a page reload helps. */
    data object Outdated : WebTabState

    /** Something broke outside the network (storage, database): only a page reload helps. */
    data object Failed : WebTabState
}

/** [Duplicate] — the tab was duplicated: its copy of the session stays with the original tab. */
enum class WebSignInNote { Revoked, Duplicate }

/** [Local] — only after the first load: the records came but could not be written. */
enum class WebSignInProblem { Expired, Offline, ServerError, Local }

/**
 * The life of a web tab: sign-in by a code approved on the phone, the first load of the family into the in-memory
 * database, the app, and back to the sign-in when the tab leaves or is revoked. A stored session (page reload)
 * skips the code, unless another open tab holds it (a duplicated tab): then the copy is dropped.
 */
class WebSignInFlow(
    private val api: SyncApi,
    private val engine: SyncEngine,
    private val store: WebSessionStore,
    private val lock: WebTabLock,
    private val server: String,
    private val deviceName: String,
    private val pollMillis: Long = 2_000L,
) {
    private val _state = MutableStateFlow<WebTabState>(WebTabState.Starting)
    val state: StateFlow<WebTabState> = _state.asStateFlow()

    private val actions = Channel<Unit>(Channel.CONFLATED)

    /** «Новый код» / «Повторить». */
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

    private suspend fun loop() {
        var note: WebSignInNote? = null
        while (true) {
            var stored = store.load()
            if (stored != null && !lock.hold(stored.session.deviceId)) {
                store.clear()
                stored = null
                note = WebSignInNote.Duplicate
            }
            if (stored == null) stored = signIn(note)?.also { lock.hold(it.session.deviceId) } ?: return outdated()
            when (load(stored)) {
                Load.Outdated -> return outdated()
                Load.Revoked -> {
                    engine.signOut()
                    note = WebSignInNote.Revoked
                    continue
                }
                Load.Ok -> Unit
            }
            _state.value = WebTabState.Ready
            val end = engine.status.first {
                it is SyncStatus.Revoked || it is SyncStatus.NotConnected || it is SyncStatus.Outdated
            }
            if (end is SyncStatus.Outdated) return outdated()
            engine.signOut()
            note = if (end is SyncStatus.Revoked) WebSignInNote.Revoked else null
        }
    }

    private fun outdated() {
        _state.value = WebTabState.Outdated
    }

    /** `null` — the server is outdated for this page. */
    private suspend fun signIn(note: WebSignInNote?): StoredWebSession? {
        while (true) {
            _state.value = WebTabState.SignIn(code = null, note = note)
            val start = try {
                api.startWebLogin(server, WebLoginStartRequest(deviceName))
            } catch (e: SyncApiException) {
                if (e.status == 426) return null
                waitForRetry(WebTabState.SignIn(null, WebSignInProblem.ServerError, note = note))
                continue
            } catch (_: SyncNetworkException) {
                waitForRetry(WebTabState.SignIn(null, WebSignInProblem.Offline, note = note))
                continue
            }
            _state.value = WebTabState.SignIn(start.code, note = note, expiresAt = start.expiresAt)
            while (true) {
                delay(pollMillis)
                val status = try {
                    api.webLoginStatus(server, start.id)
                } catch (e: SyncApiException) {
                    when (e.status) {
                        404 -> break
                        426 -> return null
                        else -> {
                            _state.value = WebTabState.SignIn(start.code, WebSignInProblem.ServerError, note = note, expiresAt = start.expiresAt)
                            continue
                        }
                    }
                } catch (_: SyncNetworkException) {
                    _state.value = WebTabState.SignIn(start.code, WebSignInProblem.Offline, note = note, expiresAt = start.expiresAt)
                    continue
                }
                val session = status.session
                if (status.status == WebLoginStatusResponse.APPROVED && session != null) {
                    return StoredWebSession(server, session).also(store::save)
                }
                _state.value = WebTabState.SignIn(start.code, note = note, expiresAt = start.expiresAt)
            }
            waitForRetry(WebTabState.SignIn(null, WebSignInProblem.Expired, note = note))
        }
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
                SyncStatus.Revoked, SyncStatus.NotConnected -> return Load.Revoked
                is SyncStatus.Connected -> waitForRetry(WebTabState.Loading(received, status.problem.forLoading()))
            }
        }
    }

    private suspend fun waitForRetry(state: WebTabState) {
        actions.tryReceive()
        _state.value = state
        actions.receive()
    }

    private fun SyncProblem?.forLoading(): WebSignInProblem = when (this) {
        is SyncProblem.Network -> WebSignInProblem.Offline
        is SyncProblem.Server -> WebSignInProblem.ServerError
        else -> WebSignInProblem.Local
    }

    private enum class Load { Ok, Revoked, Outdated }
}
