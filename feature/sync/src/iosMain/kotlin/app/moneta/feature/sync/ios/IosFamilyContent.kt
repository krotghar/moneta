package app.moneta.feature.sync.ios

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.ios.CapsuleButton
import app.moneta.core.designsystem.ios.EmptyNote
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.LinkedColumn
import app.moneta.core.designsystem.ios.PressableRow
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.SfSymbol
import app.moneta.core.designsystem.ios.nativeKeyboard
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.feature.sync.DeviceUi
import app.moneta.feature.sync.MemberUi
import app.moneta.feature.sync.NO_MEMBERS
import app.moneta.feature.sync.REVOKED_TEXT
import app.moneta.feature.sync.REVOKED_TITLE
import app.moneta.feature.sync.SyncForm
import app.moneta.feature.sync.SyncScreenState
import app.moneta.feature.sync.SyncUiState
import app.moneta.feature.sync.SyncViewModel
import app.moneta.feature.sync.deviceSubtitle
import app.moneta.feature.sync.momentText
import app.moneta.feature.sync.serverHost
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZone
import kotlin.time.Clock
import kotlin.time.Instant

@Composable
internal fun FamilyForm(link: ScrollLink, model: SyncViewModel, fields: FamilyFields) {
    val state by model.state.collectAsState()
    LinkedColumn(link) {
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            state.error?.let { ErrorRow(it) }
            if (state.form == SyncForm.Create) CreateFields(fields) else JoinFields(fields, state)
        }
    }
}

@Composable
private fun JoinFields(fields: FamilyFields, state: SyncUiState) {
    Column {
        FieldRow("Сервер", fields.server, { fields.server = it }, RowPlace.of(0, 3), "https://", keyboard = KeyboardType.Uri)
        FieldRow("Код", fields.code, { fields.code = it }, RowPlace.of(1, 3), "XXXX-XXXX", KeyboardType.Ascii, KeyboardCapitalization.Characters)
        FieldRow("Ваше имя", fields.name, { fields.name = it }, RowPlace.of(2, 3), capitals = KeyboardCapitalization.Words, last = true)
    }
    if (state.joinPrefill != null && state.joinPrefill.server == null && fields.server.isBlank()) {
        IosText("В ссылке нет адреса сервера — спросите его у того, кто пригласил", IosTheme.type.footnote, IosTheme.colors.secondary, Modifier.padding(horizontal = 32.dp))
    }
}

@Composable
private fun CreateFields(fields: FamilyFields) {
    Column {
        FieldRow("Сервер", fields.server, { fields.server = it }, RowPlace.of(0, 2), "https://", keyboard = KeyboardType.Uri)
        FieldRow("Секрет сервера", fields.secret, { fields.secret = it }, RowPlace.of(1, 2), keyboard = KeyboardType.Password)
    }
    Column {
        FieldRow("Название семьи", fields.family, { fields.family = it }, RowPlace.of(0, 2), capitals = KeyboardCapitalization.Sentences)
        FieldRow("Ваше имя", fields.name, { fields.name = it }, RowPlace.of(1, 2), capitals = KeyboardCapitalization.Words, last = true)
    }
}

@Composable
private fun ErrorRow(text: String) {
    GroupCell(RowPlace.Single) {
        PressableRow(null, Modifier.spokenRow(text, onClick = null)) {
            SfSymbol("exclamationmark.circle.fill", 20f, IosTheme.colors.red)
            IosText(text, IosTheme.type.body, IosTheme.colors.red, Modifier.weight(1f))
        }
    }
}

/** A name on the left and what is typed on the right; the large text puts one under the other. */
@Composable
private fun FieldRow(
    title: String,
    value: String,
    onValue: (String) -> Unit,
    place: RowPlace,
    hint: String = "",
    keyboard: KeyboardType = KeyboardType.Text,
    capitals: KeyboardCapitalization = KeyboardCapitalization.None,
    last: Boolean = false,
) {
    val colors = IosTheme.colors
    val body = IosTheme.type.body
    val focus = LocalFocusManager.current
    val large = IosTheme.type.large
    val align = if (large) TextAlign.Start else TextAlign.End
    val field: @Composable (Modifier) -> Unit = { modifier ->
        BasicTextField(
            value,
            onValue,
            modifier.semantics { contentDescription = title },
            textStyle = body.copy(color = colors.label, textAlign = align),
            singleLine = true,
            cursorBrush = SolidColor(colors.tint),
            keyboardOptions = nativeKeyboard(if (last) ImeAction.Done else ImeAction.Next).merge(
                KeyboardOptions(capitalization = capitals, autoCorrectEnabled = false, keyboardType = keyboard),
            ),
            keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }, onDone = { focus.clearFocus() }),
            visualTransformation = if (keyboard == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
            decorationBox = { inner ->
                Box(contentAlignment = if (large) Alignment.CenterStart else Alignment.CenterEnd) {
                    if (value.isEmpty()) IosText(hint, body, colors.tertiary, Modifier.clearAndSetSemantics {}, maxLines = 1)
                    inner()
                }
            },
        )
    }
    GroupCell(place) {
        if (large) {
            Column(Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin, vertical = 10.dp)) {
                IosText(title, IosTheme.type.subheadline, colors.secondary, Modifier.clearAndSetSemantics {})
                field(Modifier.fillMaxWidth().heightIn(min = 44.dp))
            }
        } else {
            Row(
                Modifier.fillMaxWidth().heightIn(min = IosMetrics.RowHeight).padding(horizontal = IosMetrics.Margin),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IosText(title, body, colors.label, Modifier.clearAndSetSemantics {})
                field(Modifier.weight(1f).padding(vertical = 14.dp))
            }
        }
    }
}

@Composable
internal fun FamilyContent(link: ScrollLink, model: SyncViewModel, onLeave: () -> Unit, onRevoke: (DeviceUi) -> Unit) {
    val state by model.state.collectAsState()
    var now by remember { mutableStateOf(Clock.System.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = Clock.System.now()
        }
    }
    LinkedColumn(link) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 32.dp)) {
            when (val screen = state.screen) {
                SyncScreenState.NotConnected -> Outside(model)
                is SyncScreenState.Connected -> Inside(screen, state.savedServerUrl, now, model, onLeave, onRevoke)
                SyncScreenState.Revoked -> Revoked(model)
                // The whole app is covered by «Нужна новая версия».
                SyncScreenState.Outdated -> Unit
            }
        }
    }
}

@Composable
private fun Outside(model: SyncViewModel) {
    EmptyNote("person.2.fill", "Общий бюджет семьи")
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CapsuleButton("Вступить по коду", { model.openForm(SyncForm.Join) }, prominent = true, wide = true)
        CapsuleButton("Создать семью", { model.openForm(SyncForm.Create) }, wide = true)
    }
}

@Composable
private fun Revoked(model: SyncViewModel) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SfSymbol("person.2.slash.fill", 36f, IosTheme.colors.tertiary)
        IosText(REVOKED_TITLE, IosTheme.type.title3, IosTheme.colors.label)
        IosText(REVOKED_TEXT, IosTheme.type.body.copy(textAlign = TextAlign.Center), IosTheme.colors.secondary, Modifier.fillMaxWidth())
        CapsuleButton("Понятно", model::acknowledgeRevoked, prominent = true, wide = true)
    }
}

@Composable
private fun Inside(
    screen: SyncScreenState.Connected,
    server: String?,
    now: Instant,
    model: SyncViewModel,
    onLeave: () -> Unit,
    onRevoke: (DeviceUi) -> Unit,
) {
    val zone = remember { TimeZone.currentSystemDefault() }
    val updated = when {
        screen.running -> "Синхронизирую…"
        else -> screen.lastSyncAt?.let { momentText(it, now, zone) } ?: "ещё нет"
    }
    val facts = buildList {
        add(Triple("Семья", screen.familyName.orEmpty(), false))
        add(Triple("Обновлено", updated, screen.problem != null))
        if (screen.pending > 0) add(Triple("В очереди", screen.pending.toString(), false))
        if (server != null) add(Triple("Сервер", serverHost(server), false))
    }
    facts.forEachIndexed { index, (title, value, alarm) -> ValueRow(title, value, alarm, RowPlace.of(index, facts.size)) }
    screen.problem?.let {
        Spacer(Modifier.height(16.dp))
        ErrorRow(it)
    }
    MembersHeader(invite = if (screen.isOwner) model::createInvite else null)
    if (screen.members.isEmpty()) IosText(NO_MEMBERS, IosTheme.type.body, IosTheme.colors.secondary, Modifier.padding(horizontal = 32.dp))
    screen.members.forEach { member ->
        MemberRows(member, now, zone, onRevoke)
        Spacer(Modifier.height(16.dp))
    }
    GroupCell(RowPlace.Single) {
        PressableRow(onLeave, Modifier.spokenRow("Выйти из семьи", onClick = onLeave)) {
            IosText("Выйти из семьи", IosTheme.type.body, IosTheme.colors.red)
        }
    }
}

@Composable
private fun MembersHeader(invite: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        GroupHeader("Участники", null, modifier = Modifier.weight(1f))
        if (invite != null) {
            Box(
                Modifier.heightIn(min = 44.dp).padding(end = 32.dp).clickable(remember { MutableInteractionSource() }, indication = null, onClick = invite)
                    .spokenRow("Пригласить", onClick = invite),
                contentAlignment = Alignment.BottomEnd,
            ) { IosText("Пригласить", IosTheme.type.body, IosTheme.colors.tint, Modifier.padding(bottom = 7.dp)) }
        }
    }
}

@Composable
private fun ValueRow(title: String, value: String, alarm: Boolean, place: RowPlace) {
    GroupCell(place) {
        PressableRow(null, Modifier.spokenRow("$title, $value", onClick = null)) {
            IosText(title, IosTheme.type.body, IosTheme.colors.label)
            IosText(
                value,
                IosTheme.type.body.copy(textAlign = TextAlign.End),
                if (alarm) IosTheme.colors.red else IosTheme.colors.secondary,
                Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MemberRows(member: MemberUi, now: Instant, zone: TimeZone, onRevoke: (DeviceUi) -> Unit) {
    val rows = 1 + member.devices.size
    val role = if (member.isOwner) "владелец" else "участник"
    GroupCell(RowPlace.of(0, rows)) {
        PressableRow(null, Modifier.spokenRow("${member.name}, $role", onClick = null)) {
            IosText(member.name, IosTheme.type.headline, IosTheme.colors.label, Modifier.weight(1f))
            IosText(role, IosTheme.type.body, IosTheme.colors.secondary)
        }
    }
    member.devices.forEachIndexed { index, device ->
        val revoke = if (device.canRevoke) ({ onRevoke(device) }) else null
        val subtitle = deviceSubtitle(device, now, zone)
        GroupCell(RowPlace.of(index + 1, rows)) {
            PressableRow(revoke, Modifier.spokenRow("${device.name}, $subtitle", onClick = revoke)) {
                Column(Modifier.weight(1f)) {
                    IosText(device.name, IosTheme.type.body, if (device.revoked) IosTheme.colors.tertiary else IosTheme.colors.label)
                    IosText(subtitle, IosTheme.type.subheadline, if (device.isCurrent) IosTheme.colors.tint else IosTheme.colors.secondary)
                }
                if (revoke != null) IosText("Отозвать", IosTheme.type.body, IosTheme.colors.red)
            }
        }
    }
}
