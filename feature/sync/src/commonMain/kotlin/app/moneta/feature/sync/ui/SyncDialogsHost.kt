package app.moneta.feature.sync.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.moneta.feature.sync.DeviceUi
import app.moneta.feature.sync.SyncForm
import app.moneta.feature.sync.SyncScreenState
import app.moneta.feature.sync.SyncUiState
import app.moneta.feature.sync.isWebTab
import app.moneta.feature.sync.leaveDialogTexts
import app.moneta.feature.sync.revokeText
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** The questions the screen itself asks; the forms and the invitation live in [SyncUiState]. */
internal class SyncDialogsState {
    var revokeTarget by mutableStateOf<DeviceUi?>(null)
    var confirmLeave by mutableStateOf(false)
}

@Composable
internal fun SyncDialogsHost(
    dialogs: SyncDialogsState,
    state: SyncUiState,
    now: Instant,
    timeZone: TimeZone,
    actions: SyncActions,
) {
    val connected = state.screen as? SyncScreenState.Connected
    when (state.form) {
        SyncForm.Create -> CreateFamilyDialog(state, actions)
        SyncForm.Join -> JoinFamilyDialog(state, actions)
        null -> Unit
    }
    state.invite?.let { InviteDialog(it, now, timeZone, actions.onDismissInvite) }
    dialogs.revokeTarget?.let { device ->
        ConfirmDialog(
            title = "Отозвать «${device.name}»?",
            text = revokeText(device),
            confirm = "Отозвать",
            onConfirm = {
                dialogs.revokeTarget = null
                actions.onRevoke(device.id)
            },
            onCancel = { dialogs.revokeTarget = null },
        )
    }
    if (dialogs.confirmLeave) {
        LaunchedEffect(Unit) { actions.onLeaveAsked() }
        val own = connected?.members?.flatMap { it.devices }?.firstOrNull { it.isCurrent }
        val texts = leaveDialogTexts(
            tab = isWebTab,
            pending = (connected?.pending ?: 0) + state.unsentElsewhere,
            assistants = own?.assistants.orEmpty(),
        )
        ConfirmDialog(
            title = texts.title,
            text = texts.text,
            confirm = texts.confirm,
            onConfirm = {
                dialogs.confirmLeave = false
                actions.onLeave()
            },
            onCancel = { dialogs.confirmLeave = false },
        )
    }
}
