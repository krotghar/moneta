package app.moneta.feature.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.common.UpdateServerAddress
import app.moneta.core.model.common.JoinLink
import app.moneta.core.model.common.JoinLinkInbox
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.client.web.BrowserTabs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class CreateFamilyInput(
    val server: String,
    val secret: String,
    val familyName: String,
    val memberName: String,
    val deviceName: String,
)

internal data class JoinInput(val server: String, val code: String, val memberName: String, val deviceName: String)

/** Opens the join form prefilled from [link]; a device already in a family ignores the link. */
internal suspend fun applyJoinLink(
    link: JoinLink,
    inFamily: Boolean,
    state: MutableStateFlow<SyncUiState>,
    loadServers: suspend () -> Unit,
) {
    if (inFamily) return
    loadServers()
    state.update { it.copy(form = SyncForm.Join, joinPrefill = link, error = null) }
}

internal class SyncViewModel(
    private val engine: SyncEngine,
    private val updateServer: UpdateServerAddress,
    private val joinLinks: JoinLinkInbox? = null,
    private val tabs: BrowserTabs? = null,
) : ViewModel() {

    private val local = MutableStateFlow(SyncUiState())

    val state: StateFlow<SyncUiState> = combine(engine.status, engine.family, local) { status, family, local ->
        local.copy(screen = screenState(status, family))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SyncUiState())

    init {
        val inbox = joinLinks
        if (inbox != null) {
            viewModelScope.launch {
                inbox.pending.filterNotNull().collect { link ->
                    inbox.consume()
                    // Asked of the database, not of `status`: the status is NotConnected until the engine has loaded.
                    applyJoinLink(link, inFamily = runCatching { engine.isActive() }.getOrDefault(false), local, ::loadServers)
                }
            }
        }
    }

    private suspend fun loadServers() {
        val saved = runCatching { engine.serverUrl() }.getOrNull()
        local.update { it.copy(savedServerUrl = saved) }
    }

    /** Called when the screen opens: loads the server addresses and refreshes members of a connected family. */
    fun onOpen() {
        viewModelScope.launch {
            loadServers()
            if (engine.status.value is SyncStatus.Connected) {
                try {
                    engine.refreshFamily()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Members stay as of the last sync; the status line shows connection problems.
                }
            }
        }
    }

    fun openForm(form: SyncForm) = local.update { it.copy(form = form, error = null) }

    fun closeForm() = local.update { if (it.busy) it else it.copy(form = null, error = null, joinPrefill = null) }

    fun clearError() = local.update { it.copy(error = null) }

    fun dismissInvite() = local.update { it.copy(invite = null) }

    fun createFamily(input: CreateFamilyInput) = run(SyncAction.Create, closeForm = true) {
        engine.createFamily(input.server, input.secret, input.familyName.trim(), input.memberName.trim(), input.deviceName.trim())
    }

    fun join(input: JoinInput) = run(SyncAction.Join, closeForm = true) {
        engine.join(input.server, normalizeInviteCode(input.code), input.memberName.trim(), input.deviceName.trim()) { count ->
            local.update { it.copy(received = count) }
        }
    }

    fun sync() = run(SyncAction.Sync) { engine.sync() }

    fun createInvite() = run(SyncAction.Invite) {
        val server = engine.serverUrl()
        val invite = engine.createInvite()
        local.update { it.copy(invite = inviteUi(invite.code, invite.expiresAt, server, updateServer.get())) }
    }

    fun revoke(deviceId: String) = run(SyncAction.Revoke) { engine.revokeDevice(deviceId) }

    /** «Выйти?» is on the screen. */
    fun onLeaveAsked() {
        val others = tabs ?: return
        viewModelScope.launch {
            val unsent = others.unsentElsewhere()
            local.update { it.copy(unsentElsewhere = unsent) }
        }
    }

    fun leave() = run(SyncAction.Leave) { engine.leave() }

    fun acknowledgeRevoked() = run(SyncAction.Refresh) { engine.disconnect() }

    private fun run(action: SyncAction, closeForm: Boolean = false, block: suspend () -> Unit) {
        if (local.value.busy) return
        local.update { it.copy(busy = true, error = null, received = null) }
        viewModelScope.launch {
            try {
                block()
                local.update { if (closeForm) it.copy(busy = false, form = null, joinPrefill = null) else it.copy(busy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.update { it.copy(busy = false, error = syncErrorText(e, action)) }
            }
        }
    }
}
