package app.moneta.feature.sync.wide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtSettingLine
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.feature.sync.CREATE_FAMILY_TEXT
import app.moneta.feature.sync.CREATE_FAMILY_TITLE
import app.moneta.feature.sync.DeviceUi
import app.moneta.feature.sync.JOIN_FAMILY_TEXT
import app.moneta.feature.sync.JOIN_FAMILY_TITLE
import app.moneta.feature.sync.MemberUi
import app.moneta.feature.sync.NO_MEMBERS
import app.moneta.feature.sync.OUTDATED_TEXT
import app.moneta.feature.sync.OUTDATED_TITLE
import app.moneta.feature.sync.REVOKED_TEXT
import app.moneta.feature.sync.REVOKED_TITLE
import app.moneta.feature.sync.SyncForm
import app.moneta.feature.sync.SyncScreenState
import app.moneta.feature.sync.SyncUiState
import app.moneta.feature.sync.SyncViewModel
import app.moneta.feature.sync.assistantNote
import app.moneta.feature.sync.assistantOperationCount
import app.moneta.feature.sync.deviceSubtitle
import app.moneta.feature.sync.familySyncLine
import app.moneta.feature.sync.di.FAMILY_SECTION
import app.moneta.feature.sync.isWebTab
import app.moneta.feature.sync.ownDeviceLine
import app.moneta.feature.sync.ui.SyncActions
import app.moneta.feature.sync.ui.SyncDialogsHost
import app.moneta.feature.sync.ui.SyncDialogsState
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.qualifier.named
import kotlin.time.Clock
import kotlin.time.Instant

/** Sync and family members inside the settings of a wide window. */
@Composable
fun FamilySection() {
    val viewModel = koinViewModel<SyncViewModel>(named(FAMILY_SECTION))
    val state by viewModel.state.collectAsState()
    LaunchedEffect(viewModel) { viewModel.onOpen() }
    var now by remember { mutableStateOf(Clock.System.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = Clock.System.now()
        }
    }
    val timeZone = remember { TimeZone.currentSystemDefault() }
    val month = YearMonth.of(now, timeZone)
    val tags = koinInject<TagRepository>()
    val operations = koinInject<OperationRepository>()
    val count by remember(month) { assistantOperationCount(month, tags, operations) }.collectAsState(0)
    val dialogs = remember { SyncDialogsState() }
    val actions = remember(viewModel) {
        SyncActions(
            onOpenForm = viewModel::openForm,
            onCloseForm = viewModel::closeForm,
            onCreate = viewModel::createFamily,
            onJoin = viewModel::join,
            onSync = viewModel::sync,
            onInvite = viewModel::createInvite,
            onDismissInvite = viewModel::dismissInvite,
            onRevoke = viewModel::revoke,
            onLeaveAsked = viewModel::onLeaveAsked,
            onLeave = viewModel::leave,
            onAcknowledgeRevoked = viewModel::acknowledgeRevoked,
            onErrorShown = viewModel::clearError,
        )
    }
    FamilyContent(state, count, now, timeZone, isWebTab, dialogs, actions)
    SyncDialogsHost(dialogs, state, now, timeZone, actions)
}

@Composable
private fun FamilyContent(
    state: SyncUiState,
    assistantCount: Int,
    now: Instant,
    timeZone: TimeZone,
    tab: Boolean,
    dialogs: SyncDialogsState,
    actions: SyncActions,
) {
    val colors = MonetaTheme.colors
    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
        when (val screen = state.screen) {
            SyncScreenState.NotConnected -> {
                MtSettingLine(CREATE_FAMILY_TITLE, CREATE_FAMILY_TEXT) {
                    WideButton("Создать", { actions.onOpenForm(SyncForm.Create) }, style = WideButtonStyle.Outlined)
                }
                MtSettingLine(JOIN_FAMILY_TITLE, JOIN_FAMILY_TEXT) {
                    WideButton("Вступить", { actions.onOpenForm(SyncForm.Join) }, style = WideButtonStyle.Outlined)
                }
            }
            SyncScreenState.Revoked -> {
                MtSettingLine(REVOKED_TITLE, REVOKED_TEXT, subtitleColor = colors.error) {
                    WideButton("Понятно", actions.onAcknowledgeRevoked, style = WideButtonStyle.Outlined, enabled = !state.busy)
                }
            }
            SyncScreenState.Outdated -> MtSettingLine(OUTDATED_TITLE, OUTDATED_TEXT, subtitleColor = colors.error)
            is SyncScreenState.Connected -> {
                val line = familySyncLine(screen, now, timeZone)
                MtSettingLine(
                    title = "Синхронизация",
                    subtitle = line.text,
                    subtitleColor = if (line.alert) colors.error else null,
                ) {
                    WideButton(
                        "Синхронизировать",
                        actions.onSync,
                        style = WideButtonStyle.Outlined,
                        icon = "sync",
                        enabled = !screen.running && !state.busy,
                    )
                }
                val own = ownDeviceLine(screen, tab, now, timeZone)
                MtSettingLine(own.title, own.subtitle) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (own.invite) {
                            WideButton("Пригласить", actions.onInvite, style = WideButtonStyle.Outlined, icon = "person_add", enabled = !state.busy)
                        }
                        WideButton(own.leave, { dialogs.confirmLeave = true }, style = WideButtonStyle.Text, enabled = !state.busy)
                    }
                }
                Text(
                    "Семья и помощники",
                    style = MonetaTheme.typography.titleSmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 18.dp, bottom = 4.dp),
                )
                if (screen.members.isEmpty()) Note(NO_MEMBERS)
                screen.members.forEach { member -> Member(member, now, timeZone) { dialogs.revokeTarget = it } }
                Note(assistantNote(assistantCount, YearMonth.of(now, timeZone), tab))
            }
        }
    }
    // A dialog, not a line: the button that failed may be far down the scroll. An open form shows the error itself.
    state.error?.takeIf { state.form == null }?.let { ActionError(it, actions.onErrorShown) }
}

@Composable
private fun ActionError(text: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = { MtButton("Понятно", onDismiss, variant = ButtonVariant.Text) },
    )
}

private fun YearMonth.Companion.of(now: Instant, timeZone: TimeZone): YearMonth =
    now.toLocalDateTime(timeZone).date.let { YearMonth(it.year, it.month) }

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MonetaTheme.typography.bodySmall,
        color = MonetaTheme.colors.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 10.dp),
    )
}

@Composable
private fun Member(member: MemberUi, now: Instant, timeZone: TimeZone, onRevoke: (DeviceUi) -> Unit) {
    MtSettingLine(member.name, if (member.isOwner) "владелец" else "участник")
    member.devices.forEach { device -> Device(device, now, timeZone, onRevoke) }
}

@Composable
private fun Device(device: DeviceUi, now: Instant, timeZone: TimeZone, onRevoke: (DeviceUi) -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, top = 6.dp, bottom = 6.dp).alpha(if (device.revoked) 0.5f else 1f),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val icon = when {
            device.isWeb -> "computer"
            device.isAi -> "smart_toy"
            else -> "devices"
        }
        MtIcon(icon, size = 20.dp, tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(
                device.name,
                style = MonetaTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                deviceSubtitle(device, now, timeZone),
                style = MonetaTheme.typography.bodySmall,
                color = if (device.isCurrent) colors.primary else colors.onSurfaceVariant,
            )
        }
        if (device.canRevoke) WideButton("Отозвать", { onRevoke(device) }, style = WideButtonStyle.Text)
    }
}
