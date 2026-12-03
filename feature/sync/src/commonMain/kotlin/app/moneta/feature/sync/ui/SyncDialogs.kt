package app.moneta.feature.sync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.FieldGroup
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtExtendedFab
import app.moneta.core.designsystem.component.MtFullScreenDialog
import app.moneta.core.designsystem.component.TextInputField
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Radius
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.feature.sync.CreateFamilyInput
import app.moneta.feature.sync.InviteUi
import app.moneta.feature.sync.JoinInput
import app.moneta.feature.sync.SyncUiState
import app.moneta.feature.sync.defaultDeviceName
import app.moneta.feature.sync.formatInviteCode
import app.moneta.feature.sync.inviteExpiryText
import app.moneta.feature.sync.inviteShareText
import app.moneta.feature.sync.rememberTextSharer
import app.moneta.feature.sync.serverFieldExpanded
import app.moneta.feature.sync.serverHost
import app.moneta.feature.sync.normalizeInviteCode
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

private const val INVITE_CODE_LENGTH = 8

@Composable
internal fun CreateFamilyDialog(state: SyncUiState, actions: SyncActions) {
    var expanded by rememberSaveable { mutableStateOf(serverFieldExpanded(state.savedServerUrl, state.builtInServerUrl)) }
    var server by rememberSaveable { mutableStateOf(if (expanded) state.savedServerUrl.orEmpty() else "") }
    // Not rememberSaveable: the secret must not end up in the saved state of the Activity.
    var secret by remember { mutableStateOf("") }
    var familyName by rememberSaveable { mutableStateOf("") }
    var memberName by rememberSaveable { mutableStateOf("") }
    var deviceName by rememberSaveable { mutableStateOf(defaultDeviceName()) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    val address = if (expanded) server else state.builtInServerUrl.orEmpty()
    val valid = listOf(address, secret, familyName, memberName, deviceName).all { it.isNotBlank() }
    FormDialog(
        title = "Создать семью",
        intro = "Данные этого устройства станут общими для семьи. Секрет сервера задаёт тот, кто его настроил; " +
            "вводится один раз.",
        busy = state.busy,
        busyText = "Создаю семью и отправляю данные…",
        error = state.error,
        submitText = "Создать",
        submitIcon = "group_add",
        onSubmit = {
            showErrors = true
            if (valid) actions.onCreate(CreateFamilyInput(address, secret, familyName, memberName, deviceName))
        },
        onClose = actions.onCloseForm,
    ) {
        FieldGroup {
            if (expanded) ServerField(server, { server = it }, showErrors)
            TextInputField(
                icon = "key",
                value = secret,
                onValueChange = { secret = it },
                placeholder = "Секрет сервера",
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                isError = showErrors && secret.isBlank(),
            )
            NameField("groups", "Название семьи", familyName, { familyName = it }, showErrors)
            NameField("person", "Ваше имя", memberName, { memberName = it }, showErrors)
            NameField("devices", "Имя устройства", deviceName, { deviceName = it }, showErrors)
        }
        ServerFooter(
            expanded = expanded,
            builtIn = state.builtInServerUrl,
            onExpand = {
                expanded = true
                server = ""
            },
            onCollapse = {
                expanded = false
                server = ""
            },
        )
    }
}

@Composable
internal fun JoinFamilyDialog(state: SyncUiState, actions: SyncActions) {
    val linkedServer = state.joinPrefill?.server ?: state.savedServerUrl
    var expanded by rememberSaveable { mutableStateOf(serverFieldExpanded(linkedServer, state.builtInServerUrl)) }
    var server by rememberSaveable { mutableStateOf(if (expanded) linkedServer.orEmpty() else "") }
    var code by rememberSaveable { mutableStateOf(state.joinPrefill?.code?.let(::formatInviteCode).orEmpty()) }
    var memberName by rememberSaveable { mutableStateOf("") }
    var deviceName by rememberSaveable { mutableStateOf(defaultDeviceName()) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val codeValid = normalizeInviteCode(code).length == INVITE_CODE_LENGTH
    val address = if (expanded) server else state.builtInServerUrl.orEmpty()
    val valid = codeValid && listOf(address, memberName, deviceName).all { it.isNotBlank() }
    FormDialog(
        title = "Вступить по коду",
        intro = "Код из 8 символов даст владелец семьи, он действует сутки. После вступления данные на этом " +
            "устройстве заменятся данными семьи.",
        busy = state.busy,
        busyText = "Вступаю и загружаю данные семьи…",
        error = state.error,
        submitText = "Вступить",
        submitIcon = "login",
        onSubmit = {
            showErrors = true
            if (valid) confirm = true
        },
        onClose = actions.onCloseForm,
    ) {
        FieldGroup {
            if (expanded) ServerField(server, { server = it }, showErrors)
            TextInputField(
                icon = "pin",
                value = code,
                onValueChange = { code = it.take(INVITE_CODE_LENGTH + 2) },
                placeholder = "Код приглашения",
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    keyboardType = KeyboardType.Ascii,
                    autoCorrectEnabled = false,
                ),
                isError = showErrors && !codeValid,
            )
            NameField("person", "Ваше имя", memberName, { memberName = it }, showErrors)
            NameField("devices", "Имя устройства", deviceName, { deviceName = it }, showErrors)
        }
        ServerFooter(
            expanded = expanded,
            builtIn = state.builtInServerUrl,
            onExpand = {
                expanded = true
                server = ""
            },
            onCollapse = {
                expanded = false
                server = ""
            },
        )
        val linkServer = state.joinPrefill?.server
        if (linkServer != null && expanded) {
            Text(
                "Ссылка ведёт на сервер ${serverHost(linkServer)}",
                style = MonetaTheme.typography.bodySmall,
                color = MonetaTheme.colors.error,
            )
        }
    }
    if (confirm) {
        ConfirmDialog(
            title = "Заменить данные?",
            text = "Данные на этом устройстве будут заменены данными семьи. Если они нужны — сначала сохраните " +
                "резервную копию в «Ещё»." + if (expanded) " Сервер: ${serverHost(address)}." else "",
            confirm = "Заменить и вступить",
            onConfirm = {
                confirm = false
                actions.onJoin(JoinInput(address, code, memberName, deviceName))
            },
            onCancel = { confirm = false },
        )
    }
}

/** Under the fields: the built-in server with «Другой сервер», or a hint for a custom one with a way back. */
@Composable
private fun ServerFooter(expanded: Boolean, builtIn: String?, onExpand: () -> Unit, onCollapse: () -> Unit) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        if (expanded) {
            Text(
                "Свой сервер — адрес даст тот, кто его настроил",
                style = typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (builtIn != null) MtButton("Сервер по умолчанию", onCollapse, variant = ButtonVariant.Text)
        } else if (builtIn != null) {
            Text(
                "Сервер: ${serverHost(builtIn)}",
                style = typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            MtButton("Другой сервер", onExpand, variant = ButtonVariant.Text, icon = "dns")
        }
    }
}

@Composable
private fun ServerField(value: String, onValueChange: (String) -> Unit, showErrors: Boolean) {
    TextInputField(
        icon = "dns",
        value = value,
        onValueChange = onValueChange,
        placeholder = "Адрес сервера, https://…",
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        isError = showErrors && value.isBlank(),
    )
}

@Composable
private fun NameField(icon: String, placeholder: String, value: String, onValueChange: (String) -> Unit, showErrors: Boolean) {
    TextInputField(
        icon = icon,
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        isError = showErrors && value.isBlank(),
    )
}

@Composable
private fun FormDialog(
    title: String,
    intro: String,
    busy: Boolean,
    busyText: String,
    error: String?,
    submitText: String,
    submitIcon: String,
    onSubmit: () -> Unit,
    onClose: () -> Unit,
    fields: @Composable () -> Unit,
) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    MtFullScreenDialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Spacing.space1),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose, enabled = !busy, modifier = Modifier.size(48.dp)) {
                    MtIcon("close", tint = colors.onSurface, contentDescription = "Закрыть")
                }
                Text(title, style = typography.titleLarge, color = colors.onSurface, modifier = Modifier.padding(start = Spacing.space1))
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.space4, vertical = Spacing.space2),
                verticalArrangement = Arrangement.spacedBy(Spacing.space4),
            ) {
                Text(intro, style = typography.bodyMedium, color = colors.onSurfaceVariant)
                fields()
                when {
                    busy -> Text(busyText, style = typography.bodyMedium, color = colors.onSurfaceVariant)
                    error != null -> Text(error, style = typography.bodyMedium, color = colors.error)
                }
                Spacer(Modifier.height(88.dp))
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(Spacing.space4)) {
            MtExtendedFab(submitText, onClick = { if (!busy) onSubmit() }, icon = submitIcon)
        }
    }
}

@Composable
internal fun InviteDialog(invite: InviteUi, now: Instant, timeZone: TimeZone, onDismiss: () -> Unit) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val sharer = rememberTextSharer()
    var copied by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { MtIcon("person_add") },
        title = { Text("Код приглашения") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.space3)) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.space1), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .clip(RoundedCornerShape(Radius.md))
                            .background(colors.surfaceContainerHighest)
                            .clickable(role = Role.Button) {
                                clipboard.setText(AnnotatedString(formatInviteCode(invite.code)))
                                copied = true
                            }
                            .padding(horizontal = Spacing.space4),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            formatInviteCode(invite.code),
                            style = typography.headlineMedium.copy(letterSpacing = 2.sp),
                            color = colors.onSurface,
                        )
                        MtIcon(
                            if (copied) "check" else "content_copy",
                            tint = if (copied) colors.primary else colors.onSurfaceVariant,
                        )
                    }
                    Text(
                        if (copied) "Код скопирован" else "Нажмите на код, чтобы скопировать",
                        style = typography.bodySmall,
                        color = if (copied) colors.primary else colors.onSurfaceVariant,
                    )
                }
                Text(
                    "${inviteExpiryText(invite.expiresAt, now, timeZone)}. Один код — одно устройство. " +
                        "Отправьте приглашение — по ссылке приложение само откроет вступление.",
                    style = typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            MtButton(
                "Поделиться",
                {
                    val text = inviteShareText(invite.code, invite.link, invite.expiresAt, now, timeZone)
                    if (sharer != null) {
                        sharer(text)
                    } else {
                        clipboard.setText(AnnotatedString(text))
                        copied = true
                    }
                },
                variant = ButtonVariant.Text,
                icon = "share",
            )
        },
        dismissButton = { MtButton("Готово", onDismiss, variant = ButtonVariant.Text) },
    )
}

@Composable
internal fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            MtButton(confirm, onConfirm, variant = ButtonVariant.Text, contentColor = MonetaTheme.colors.error)
        },
        dismissButton = { MtButton("Отмена", onCancel, variant = ButtonVariant.Text) },
    )
}
