package app.moneta.feature.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.client.engine.SyncStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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

internal class SyncViewModel(private val engine: SyncEngine) : ViewModel() {

    private val local = MutableStateFlow(SyncUiState())

    val state: StateFlow<SyncUiState> = combine(engine.status, engine.family, local) { status, family, local ->
        local.copy(screen = screenState(status, family))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SyncUiState())

    /** Called when the screen opens: prefills the server address and refreshes members of a connected family. */
    fun onOpen() {
        viewModelScope.launch {
            val url = runCatching { engine.serverUrl() }.getOrNull()
            if (url != null) local.update { it.copy(serverUrl = url) }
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

    fun closeForm() = local.update { if (it.busy) it else it.copy(form = null, error = null) }

    fun clearError() = local.update { it.copy(error = null) }

    fun dismissInvite() = local.update { it.copy(invite = null) }

    fun createFamily(input: CreateFamilyInput) = run(SyncAction.Create, closeForm = true) {
        local.update { it.copy(serverUrl = input.server.trim()) }
        engine.createFamily(input.server, input.secret, input.familyName.trim(), input.memberName.trim(), input.deviceName.trim())
    }

    fun join(input: JoinInput) = run(SyncAction.Join, closeForm = true) {
        local.update { it.copy(serverUrl = input.server.trim()) }
        engine.join(input.server, normalizeInviteCode(input.code), input.memberName.trim(), input.deviceName.trim())
    }

    fun sync() = run(SyncAction.Sync) { engine.sync() }

    fun createInvite() = run(SyncAction.Invite) {
        val invite = engine.createInvite()
        val server = engine.serverUrl().orEmpty()
        local.update { it.copy(invite = InviteUi(invite.code, invite.expiresAt, inviteLink(server, invite.code))) }
    }

    fun revoke(deviceId: String) = run(SyncAction.Revoke) { engine.revokeDevice(deviceId) }

    fun leave() = run(SyncAction.Leave) { engine.leave() }

    fun acknowledgeRevoked() = run(SyncAction.Refresh) { engine.disconnect() }

    private fun run(action: SyncAction, closeForm: Boolean = false, block: suspend () -> Unit) {
        if (local.value.busy) return
        local.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                block()
                local.update { if (closeForm) it.copy(busy = false, form = null) else it.copy(busy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.update { it.copy(busy = false, error = syncErrorText(e, action)) }
            }
        }
    }
}
