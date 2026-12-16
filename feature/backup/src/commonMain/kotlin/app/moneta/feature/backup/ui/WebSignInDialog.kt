package app.moneta.feature.backup.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import app.moneta.core.designsystem.component.TextInputField
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.WebSignInCheck
import kotlinx.coroutines.launch

private const val WEB_CODE_LENGTH = 6

/**
 * «Войти в веб-версию»: код из браузера → что подтверждаете (браузер получит все данные семьи от имени [member]) →
 * подтверждено. Без второго шага вход не подтверждается: код могли прислать чужие.
 */
@Composable
internal fun WebSignInDialog(
    member: String,
    inspect: suspend (code: String) -> WebSignInCheck,
    approve: suspend (code: String) -> SignInResult,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf("") }
    // Not saved: a request cut off by recreating the screen must not leave the dialog locked.
    var busy by remember { mutableStateOf(false) }
    var browser by rememberSaveable { mutableStateOf<String?>(null) }
    var done by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    fun next() {
        if (busy || code.length != WEB_CODE_LENGTH) return
        busy = true
        error = null
        scope.launch {
            val check = try {
                inspect(code)
            } finally {
                busy = false
            }
            when (check) {
                is WebSignInCheck.Found -> browser = check.browser
                is WebSignInCheck.Failed -> error = webSignInError(check.reason)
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
                    browser = null
                    error = webSignInError(result)
                }
            }
        }
    }

    WebSignInDialogContent(
        step = if (done) WebSignInStep.Done else browser?.let(WebSignInStep::Confirm) ?: WebSignInStep.Code,
        member = member,
        code = code,
        onCodeChange = { input ->
            code = input.uppercase().filter { it.isLetterOrDigit() }.take(WEB_CODE_LENGTH)
            error = null
        },
        error = error,
        busy = busy,
        onNext = ::next,
        onAllow = ::allow,
        onDismiss = onDismiss,
    )
}

internal sealed interface WebSignInStep {
    data object Code : WebSignInStep

    data class Confirm(val browser: String) : WebSignInStep

    data object Done : WebSignInStep
}

@Composable
internal fun WebSignInDialogContent(
    step: WebSignInStep,
    member: String,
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
                    WebSignInStep.Done -> "check_circle"
                    is WebSignInStep.Confirm -> "warning"
                    WebSignInStep.Code -> "computer"
                },
            )
        },
        title = {
            Text(
                when (step) {
                    WebSignInStep.Done -> "Вход подтверждён"
                    is WebSignInStep.Confirm -> "Разрешить вход?"
                    WebSignInStep.Code -> "Вход в веб-версию"
                },
            )
        },
        text = {
            Column {
                when (step) {
                    WebSignInStep.Done -> Text("Вернитесь в браузер.")
                    is WebSignInStep.Confirm -> Text(
                        "Браузер «${step.browser}» получит доступ ко всем данным семьи — операциям, счетам, бюджету — и " +
                            "сможет их менять от имени $member. Подтверждайте, только если сами открыли moneta на своём " +
                            "компьютере. Если код вам прислали или продиктовали — нажмите «Отмена».",
                    )
                    WebSignInStep.Code -> {
                        Text("Откройте moneta в браузере на компьютере и введите код, который он показывает.")
                        TextInputField(
                            icon = "password",
                            value = code,
                            onValueChange = onCodeChange,
                            placeholder = "Код из браузера",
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
        },
        confirmButton = {
            when (step) {
                WebSignInStep.Done -> MtButton("Готово", onDismiss, variant = ButtonVariant.Text)
                is WebSignInStep.Confirm ->
                    MtButton(if (busy) "Разрешаем…" else "Разрешить вход", onAllow, variant = ButtonVariant.Text, enabled = !busy)
                WebSignInStep.Code -> MtButton(
                    if (busy) "Проверяем…" else "Далее",
                    onNext,
                    variant = ButtonVariant.Text,
                    enabled = !busy && code.length == WEB_CODE_LENGTH,
                )
            }
        },
        dismissButton = if (step == WebSignInStep.Done) null else ({ MtButton("Отмена", onDismiss, variant = ButtonVariant.Text, enabled = !busy) }),
    )
}

private fun webSignInError(result: SignInResult): String? = when (result) {
    SignInResult.Approved -> null
    SignInResult.NotFound -> "Код не подошёл или устарел — обновите страницу в браузере и введите новый."
    SignInResult.NotInFamily -> "Войти можно только с устройства, которое в семье."
    SignInResult.RateLimited -> "Слишком много попыток. Подождите минуту и попробуйте снова."
    SignInResult.ServerError -> "Сервер не смог подтвердить вход. Попробуйте позже."
    SignInResult.Offline -> "Нет связи с сервером. Проверьте интернет и попробуйте ещё раз."
}
