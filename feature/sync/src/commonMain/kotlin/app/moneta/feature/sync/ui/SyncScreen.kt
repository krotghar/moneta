package app.moneta.feature.sync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtFabStack
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.feature.sync.CreateFamilyInput
import app.moneta.feature.sync.DeviceUi
import app.moneta.feature.sync.JoinInput
import app.moneta.feature.sync.MemberUi
import app.moneta.feature.sync.SyncForm
import app.moneta.feature.sync.SyncScreenState
import app.moneta.feature.sync.SyncUiState
import app.moneta.feature.sync.SyncViewModel
import app.moneta.feature.sync.deviceSubtitle
import app.moneta.feature.sync.isWebTab
import app.moneta.feature.sync.leaveDialogTexts
import app.moneta.feature.sync.revokeText
import app.moneta.feature.sync.statusLine
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZone
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Clock
import kotlin.time.Instant

@Composable
internal fun SyncScreen(onBack: () -> Unit) {
    val viewModel = koinViewModel<SyncViewModel>()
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
    SyncContent(
        state = state,
        now = now,
        timeZone = timeZone,
        actions = SyncActions(
            onBack = onBack,
            onOpenForm = viewModel::openForm,
            onCloseForm = viewModel::closeForm,
            onCreate = viewModel::createFamily,
            onJoin = viewModel::join,
            onSync = viewModel::sync,
            onInvite = viewModel::createInvite,
            onDismissInvite = viewModel::dismissInvite,
            onRevoke = viewModel::revoke,
            onLeave = viewModel::leave,
            onAcknowledgeRevoked = viewModel::acknowledgeRevoked,
            onErrorShown = viewModel::clearError,
        ),
    )
}

internal class SyncActions(
    val onBack: () -> Unit = {},
    val onOpenForm: (SyncForm) -> Unit = {},
    val onCloseForm: () -> Unit = {},
    val onCreate: (CreateFamilyInput) -> Unit = {},
    val onJoin: (JoinInput) -> Unit = {},
    val onSync: () -> Unit = {},
    val onInvite: () -> Unit = {},
    val onDismissInvite: () -> Unit = {},
    val onRevoke: (String) -> Unit = {},
    val onLeave: () -> Unit = {},
    val onAcknowledgeRevoked: () -> Unit = {},
    val onErrorShown: () -> Unit = {},
)

@Composable
internal fun SyncContent(state: SyncUiState, now: Instant, timeZone: TimeZone, actions: SyncActions) {
    val colors = MonetaTheme.colors
    val snackbar = remember { SnackbarHostState() }
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    var revokeTarget by remember { mutableStateOf<DeviceUi?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }
    val connected = state.screen as? SyncScreenState.Connected

    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = menuExpanded,
        onBackCompleted = { menuExpanded = false },
    )
    LaunchedEffect(state.error, state.form) {
        val error = state.error
        if (error != null && state.form == null) {
            snackbar.showSnackbar(error)
            actions.onErrorShown()
        }
    }

    Box(Modifier.fillMaxSize().background(colors.surface)) {
        Column(Modifier.fillMaxSize()) {
            SyncTopBar(onBack = actions.onBack)
            if (state.busy && state.form == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                Spacer(Modifier.height(4.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (val screen = state.screen) {
                    SyncScreenState.NotConnected -> NotConnectedContent(actions.onOpenForm)
                    is SyncScreenState.Connected ->
                        ConnectedContent(screen, now, timeZone, onRevoke = { revokeTarget = it })
                    SyncScreenState.Revoked -> MessageContent(
                        icon = "link_off",
                        title = "Устройство отключено",
                        text = "Владелец семьи отключил это устройство, или оно вышло из семьи. Данные остаются здесь: " +
                            "их можно смотреть и сохранить в резервную копию, но изменения больше не отправляются.",
                        button = "Понятно",
                        onButton = actions.onAcknowledgeRevoked,
                    )
                    SyncScreenState.Outdated -> MessageContent(
                        icon = "system_update",
                        title = "Обновите приложение",
                        text = "Сервер говорит на другой версии протокола. Синхронизация продолжится после обновления.",
                    )
                }
            }
        }
        if (connected != null) {
            MtFabStack(
                mainText = "Синхронизировать",
                mainIcon = "sync",
                onMain = actions.onSync,
                items = buildList {
                    if (connected.isOwner && !isWebTab) add(FabMenuItem("Пригласить", "person_add") { actions.onInvite() })
                    add(FabMenuItem(if (isWebTab) "Выйти" else "Выйти из семьи", "logout", danger = true) { confirmLeave = true })
                },
                expanded = menuExpanded,
                onExpandedChange = { menuExpanded = it },
            )
        }
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).padding(
                start = 12.dp,
                end = 12.dp,
                bottom = if (connected != null) 144.dp else 16.dp,
            ),
        )
    }

    when (state.form) {
        SyncForm.Create -> CreateFamilyDialog(state, actions)
        SyncForm.Join -> JoinFamilyDialog(state, actions)
        null -> Unit
    }
    state.invite?.let { InviteDialog(it, now, timeZone, actions.onDismissInvite) }
    revokeTarget?.let { device ->
        ConfirmDialog(
            title = "Отозвать «${device.name}»?",
            text = revokeText(device),
            confirm = "Отозвать",
            onConfirm = {
                revokeTarget = null
                actions.onRevoke(device.id)
            },
            onCancel = { revokeTarget = null },
        )
    }
    if (confirmLeave) {
        val own = connected?.members?.flatMap { it.devices }?.firstOrNull { it.isCurrent }
        val texts = leaveDialogTexts(
            tab = isWebTab,
            pending = connected?.pending ?: 0,
            claudeConnections = own?.claudeConnections ?: 0,
        )
        ConfirmDialog(
            title = texts.title,
            text = texts.text,
            confirm = texts.confirm,
            onConfirm = {
                confirmLeave = false
                actions.onLeave()
            },
            onCancel = { confirmLeave = false },
        )
    }
}

@Composable
private fun SyncTopBar(onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Spacing.space1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            MtIcon("arrow_back", tint = MonetaTheme.colors.onSurface, contentDescription = "Назад")
        }
        Text(
            "Синхронизация",
            style = MonetaTheme.typography.titleLarge,
            color = MonetaTheme.colors.onSurface,
            maxLines = 1,
            modifier = Modifier.weight(1f).padding(start = Spacing.space1),
        )
    }
}

@Composable
private fun NotConnectedContent(onOpenForm: (SyncForm) -> Unit) {
    val colors = MonetaTheme.colors
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(
            "Семья — один общий бюджет: счета, операции и конверты видят все участники. " +
                "Устройства обмениваются изменениями через ваш сервер.",
            style = MonetaTheme.typography.bodyLarge,
            color = colors.onSurface,
            modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        )
        SectionCaption("Подключение")
        OptionRow(
            icon = "group_add",
            title = "Создать семью",
            subtitle = "Данные этого устройства станут общими",
            onClick = { onOpenForm(SyncForm.Create) },
        )
        OptionRow(
            icon = "login",
            title = "Вступить по коду",
            subtitle = "Код даст владелец; данные здесь заменятся данными семьи",
            onClick = { onOpenForm(SyncForm.Join) },
        )
    }
}

@Composable
private fun OptionRow(icon: String, title: String, subtitle: String, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = MonetaTheme.typography.bodyLarge, color = colors.onSurface)
            Text(subtitle, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        MtIcon("chevron_right", tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun Avatar(icon: String, modifier: Modifier = Modifier) {
    Box(
        modifier.size(40.dp).background(MonetaTheme.colors.surfaceContainerHigh, MtShapes.full),
        contentAlignment = Alignment.Center,
    ) {
        MtIcon(icon, tint = MonetaTheme.colors.onSurfaceVariant)
    }
}

@Composable
private fun SectionCaption(text: String) {
    Text(
        text.uppercase(),
        style = MonetaTheme.typography.labelSmall,
        color = MonetaTheme.colors.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(
            start = Spacing.space4,
            end = Spacing.space4,
            top = Spacing.space4,
            bottom = Spacing.space1,
        ),
    )
}

@Composable
private fun ConnectedContent(
    screen: SyncScreenState.Connected,
    now: Instant,
    timeZone: TimeZone,
    onRevoke: (DeviceUi) -> Unit,
) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space2),
            verticalArrangement = Arrangement.spacedBy(Spacing.space1),
        ) {
            Text(
                screen.familyName ?: "Семья",
                style = typography.headlineSmall,
                color = colors.onSurface,
            )
            Text(
                if (screen.isOwner) "Вы — владелец семьи" else "Вы — участник семьи",
                style = typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            Row(
                Modifier.padding(top = Spacing.space2),
                horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (screen.running) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    MtIcon(if (screen.problem == null) "cloud_done" else "cloud_off", size = 18.dp, tint = colors.onSurfaceVariant)
                }
                Text(
                    statusLine(screen.running, screen.lastSyncAt, screen.pending, now, timeZone),
                    style = typography.bodyMedium,
                    color = colors.onSurface,
                )
            }
            screen.problem?.let { Text(it, style = typography.bodySmall, color = colors.error) }
        }
        SectionCaption("Участники")
        if (screen.members.isEmpty()) {
            Text(
                "Список участников появится после синхронизации",
                style = typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space2),
            )
        }
        screen.members.forEach { member -> MemberBlock(member, now, timeZone, onRevoke) }
        Spacer(Modifier.height(160.dp))
    }
}

@Composable
private fun MemberBlock(member: MemberUi, now: Instant, timeZone: TimeZone, onRevoke: (DeviceUi) -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar("person")
        Column(Modifier.weight(1f)) {
            Text(member.name, style = MonetaTheme.typography.bodyLarge, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (member.isOwner) "владелец" else "участник",
                style = MonetaTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
    member.devices.forEach { device -> DeviceRow(device, now, timeZone, onRevoke) }
}

@Composable
private fun DeviceRow(device: DeviceUi, now: Instant, timeZone: TimeZone, onRevoke: (DeviceUi) -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 72.dp, end = Spacing.space2)
            .alpha(if (device.revoked) 0.5f else 1f),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val icon = when {
            device.isWeb -> "computer"
            device.isAi -> "smart_toy"
            else -> "devices"
        }
        MtIcon(icon, size = 20.dp, tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(vertical = Spacing.space1)) {
            Text(device.name, style = MonetaTheme.typography.bodyMedium, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                deviceSubtitle(device, now, timeZone),
                style = MonetaTheme.typography.bodySmall,
                color = if (device.isCurrent) colors.primary else colors.onSurfaceVariant,
            )
        }
        if (device.canRevoke) {
            MtButton("Отозвать", { onRevoke(device) }, variant = ButtonVariant.Text)
        }
    }
}

@Composable
private fun MessageContent(icon: String, title: String, text: String, button: String? = null, onButton: () -> Unit = {}) {
    val colors = MonetaTheme.colors
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space3),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(Spacing.space6))
        MtIcon(icon, size = 48.dp, tint = colors.onSurfaceVariant)
        Text(title, style = MonetaTheme.typography.titleLarge, color = colors.onSurface)
        Text(text, style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        if (button != null) MtButton(button, onButton)
    }
}
