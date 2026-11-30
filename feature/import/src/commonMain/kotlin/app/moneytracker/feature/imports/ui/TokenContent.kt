package app.moneytracker.feature.imports.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.icon.MtIcons
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Radius
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.feature.imports.ImportUiState
import app.moneytracker.feature.imports.ui.text.ImportTexts
import app.moneytracker.feature.imports.ui.text.text
import kotlinx.coroutines.launch

private const val INTRO =
    "Перенесём счета, категории, получателей, операции, бюджеты и правила регулярных операций. " +
        "Повторный импорт подтянет только новое, без дублей."
private const val TOKEN_LABEL = "Токен доступа"
private const val STORED_HINT =
    "Токен хранится только на этом устройстве и никуда не отправляется, кроме сервера Дзен-мани."
private const val WHERE_TITLE = "Где взять токен"
private val WHERE_STEPS = listOf(
    "Откройте страницу получения токена для Дзен-мани в браузере.",
    "Войдите в свой аккаунт Дзен-мани.",
    "Скопируйте токен и вставьте сюда.",
)
private const val WHAT_TITLE = "Что будет перенесено"
private val WHAT_ITEMS = listOf(
    "Первый тег операции — категория, остальные — метки",
    "Бюджеты месяцев станут суммами в конвертах, без прогноза; доходы — в «Свободные»",
)
private const val WHAT_RECURRING = "Регулярные операции — только те, что вы отметите"

@Composable
internal fun TokenContent(
    state: ImportUiState.TokenInput,
    tokenText: String,
    onTokenTextChange: (String) -> Unit,
    actions: ImportActions,
    modifier: Modifier = Modifier,
) {
    val colors = MoneyTrackerTheme.colors
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        verticalArrangement = Arrangement.spacedBy(Spacing.space4),
    ) {
        Text(INTRO, style = MoneyTrackerTheme.typography.bodyLarge, color = colors.onSurface)
        TokenField(state, tokenText, onTokenTextChange, actions)
        WhereToGet()
        WhatTransfers()
    }
}

@Composable
private fun TokenField(
    state: ImportUiState.TokenInput,
    tokenText: String,
    onTokenTextChange: (String) -> Unit,
    actions: ImportActions,
) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    // Not rememberSaveable: the token must not end up in the saved state of the Activity.
    var visible by remember { mutableStateOf(false) }
    val isError = state.error != null
    val lineColor = if (isError) colors.error else colors.primary
    val startImport = {
        if (tokenText.isNotBlank()) actions.onStartWithToken(tokenText)
        else if (state.hasSavedToken) actions.onUseSavedToken()
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(TOKEN_LABEL, style = typography.labelLarge, color = colors.onSurfaceVariant)
        Box(
            Modifier
                .fillMaxWidth()
                .background(colors.surfaceContainerHighest, RoundedCornerShape(topStart = Radius.xs, topEnd = Radius.xs))
                .drawBehind {
                    val stroke = 2.dp.toPx()
                    drawLine(lineColor, Offset(0f, size.height - stroke / 2), Offset(size.width, size.height - stroke / 2), stroke)
                },
        ) {
            TextField(
                value = tokenText,
                onValueChange = onTokenTextChange,
                modifier = Modifier.fillMaxWidth().height(56.dp).semantics { contentDescription = TOKEN_LABEL },
                singleLine = true,
                isError = isError,
                textStyle = typography.bodyLarge.copy(letterSpacing = 2.sp),
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { startImport() }),
                trailingIcon = {
                    Row {
                        ImportIconButton(
                            icon = if (visible) "visibility_off" else "visibility",
                            contentDescription = if (visible) ImportTexts.HIDE_TOKEN else ImportTexts.SHOW_TOKEN,
                            onClick = { visible = !visible },
                        )
                        ImportIconButton(
                            icon = "content_paste",
                            contentDescription = ImportTexts.PASTE_TOKEN,
                            onClick = {
                                scope.launch {
                                    val pasted = runCatching { clipboard.readPlainText() }.getOrNull()?.trim()
                                    if (!pasted.isNullOrEmpty()) onTokenTextChange(pasted)
                                }
                            },
                        )
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    errorContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    errorIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    focusedTextColor = colors.onSurface,
                    unfocusedTextColor = colors.onSurface,
                    errorTextColor = colors.onSurface,
                    cursorColor = lineColor,
                    errorCursorColor = colors.error,
                ),
            )
        }
        state.error?.let { error ->
            Text(error.text(), style = typography.bodySmall, color = colors.error)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
            MtIcon("lock", size = 16.dp, tint = colors.onSurfaceVariant)
            Text(STORED_HINT, style = typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (state.hasSavedToken) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    ImportTexts.SAVED_TOKEN_HINT,
                    Modifier.weight(1f),
                    style = typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                MtButton(ImportTexts.FORGET_TOKEN, actions.onForgetToken, variant = ButtonVariant.Text)
            }
        }
    }
}

@Composable
private fun WhereToGet() {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    Column(
        Modifier.fillMaxWidth().background(colors.surfaceContainerLow, MtShapes.md).padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        Text(WHERE_TITLE, style = typography.titleSmall, color = colors.onSurface)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
            WHERE_STEPS.forEachIndexed { index, step ->
                Row {
                    Text(
                        "${index + 1}.",
                        Modifier.width(20.dp),
                        style = typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                    Text(step, style = typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun WhatTransfers() {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
        Text(
            WHAT_TITLE.uppercase(),
            style = typography.labelSmall.copy(letterSpacing = 0.3.sp),
            color = colors.onSurfaceVariant,
        )
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            WHAT_ITEMS.forEach { WhatRow("check", colors.primary, it) }
            WhatRow(MtIcons.PLANNED, MoneyTrackerTheme.extendedColors.planned, WHAT_RECURRING)
        }
    }
}

@Composable
private fun WhatRow(icon: String, tint: Color, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.width(24.dp), contentAlignment = Alignment.TopCenter) { MtIcon(icon, size = 18.dp, tint = tint) }
        Text(text, style = MoneyTrackerTheme.typography.bodyMedium, color = MoneyTrackerTheme.colors.onSurface)
    }
}
