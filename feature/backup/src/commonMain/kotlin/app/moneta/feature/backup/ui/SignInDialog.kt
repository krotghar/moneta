package app.moneta.feature.backup.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.window.DialogProperties
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtFieldEscape
import app.moneta.core.designsystem.component.TextInputField
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.common.SignInResult
import kotlinx.coroutines.launch

private const val SIGN_IN_CODE_LENGTH = 6

/** What one sign-in by code says and shows; the steps and their behaviour are the same for all of them. */
internal class SignInDialogTexts(
    val codeIcon: String,
    val codeTitle: String,
    val codeText: String,
    val codePlaceholder: String,
    val confirmTitle: String,
    val confirmButton: String,
    val doneTitle: String,
    val doneText: String,
    val error: (SignInResult) -> String?,
)

internal sealed interface SignInStep {
    data object Code : SignInStep

    /** [text] says what exactly gets access; [warning] goes above it and stands out. */
    data class Confirm(val text: String, val warning: String? = null) : SignInStep

    data object Done : SignInStep
}

internal sealed interface SignInCheck {
    data class Found(val confirmText: String, val warning: String? = null) : SignInCheck

    data class Failed(val reason: SignInResult) : SignInCheck
}

/**
 * Code from another screen → what is being approved → approved. Nothing is approved without the second step: the code
 * could have been sent by a stranger. [initialCode] goes to the second step by itself.
 */
@Composable
internal fun SignInDialog(
    texts: SignInDialogTexts,
    inspect: suspend (code: String) -> SignInCheck,
    approve: suspend (code: String) -> SignInResult,
    onDismiss: () -> Unit,
    initialCode: String? = null,
) {
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf(initialCode.orEmpty()) }
    // Not saved: a request cut off by recreating the screen must not leave the dialog locked.
    var busy by remember { mutableStateOf(false) }
    var confirmText by rememberSaveable { mutableStateOf<String?>(null) }
    var warning by rememberSaveable { mutableStateOf<String?>(null) }
    var done by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    fun next() {
        if (busy || code.length != SIGN_IN_CODE_LENGTH) return
        busy = true
        error = null
        scope.launch {
            val check = try {
                inspect(code)
            } finally {
                busy = false
            }
            when (check) {
                is SignInCheck.Found -> {
                    warning = check.warning
                    confirmText = check.confirmText
                }
                is SignInCheck.Failed -> error = texts.error(check.reason)
            }
        }
    }

    fun allow() {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            val result = try {
                approve(code)
            } finally {
                busy = false
            }
            when (result) {
                SignInResult.Approved -> done = true
                else -> {
                    confirmText = null
                    error = texts.error(result)
                }
            }
        }
    }

    LaunchedEffect(Unit) { if (initialCode != null && confirmText == null && !done) next() }

    SignInDialogContent(
        texts = texts,
        step = if (done) SignInStep.Done else confirmText?.let { SignInStep.Confirm(it, warning) } ?: SignInStep.Code,
        code = code,
        onCodeChange = { input ->
            code = input.uppercase().filter { it.isLetterOrDigit() }.take(SIGN_IN_CODE_LENGTH)
            error = null
        },
        error = error,
        busy = busy,
        onNext = ::next,
        onAllow = ::allow,
        onDismiss = onDismiss,
    )
}

@Composable
internal fun SignInDialogContent(
    texts: SignInDialogTexts,
    step: SignInStep,
    code: String,
    onCodeChange: (String) -> Unit,
    error: String?,
    busy: Boolean,
    onNext: () -> Unit,
    onAllow: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        // Тап мимо не стирает набранный код: закрыть — только «Отмена» или «Назад».
        properties = DialogProperties(dismissOnClickOutside = false),
        icon = {
            MtIcon(
                when (step) {
                    SignInStep.Done -> "check_circle"
                    is SignInStep.Confirm -> "warning"
                    SignInStep.Code -> texts.codeIcon
                },
            )
        },
        title = {
            Text(
                when (step) {
                    SignInStep.Done -> texts.doneTitle
                    is SignInStep.Confirm -> texts.confirmTitle
                    SignInStep.Code -> texts.codeTitle
                },
            )
        },
        text = {
            MtFieldEscape { escape ->
                Column(escape.verticalScroll(rememberScrollState())) {
                    when (step) {
                        SignInStep.Done -> Text(texts.doneText)
                        is SignInStep.Confirm -> {
                            step.warning?.let { Warning(it) }
                            Text(step.text)
                        }
                        SignInStep.Code -> {
                            Text(texts.codeText)
                            TextInputField(
                                icon = "password",
                                value = code,
                                onValueChange = onCodeChange,
                                placeholder = texts.codePlaceholder,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Characters,
                                    autoCorrectEnabled = false,
                                    keyboardType = KeyboardType.Ascii,
                                ),
                                isError = error != null,
                                modifier = Modifier.padding(top = Spacing.space3),
                            )
                        }
                    }
                    error?.let {
                        Text(it, color = MonetaTheme.colors.error, modifier = Modifier.padding(top = Spacing.space2))
                    }
                }
            }
        },
        confirmButton = {
            when (step) {
                SignInStep.Done -> MtButton("Готово", onDismiss, variant = ButtonVariant.Text)
                is SignInStep.Confirm ->
                    MtButton(if (busy) "Разрешаем…" else texts.confirmButton, onAllow, variant = ButtonVariant.Text, enabled = !busy)
                SignInStep.Code -> MtButton(
                    if (busy) "Проверяем…" else "Далее",
                    onNext,
                    variant = ButtonVariant.Text,
                    enabled = !busy && code.length == SIGN_IN_CODE_LENGTH,
                )
            }
        },
        dismissButton = if (step == SignInStep.Done) null else ({ MtButton("Отмена", onDismiss, variant = ButtonVariant.Text, enabled = !busy) }),
    )
}

@Composable
private fun Warning(text: String) {
    Text(
        text,
        color = MonetaTheme.colors.onErrorContainer,
        style = MonetaTheme.typography.titleSmall,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = Spacing.space3)
            .background(MonetaTheme.colors.errorContainer, MtShapes.md)
            .padding(Spacing.space3),
    )
}
