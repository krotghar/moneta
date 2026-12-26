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
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtFieldEscape
import app.moneta.core.designsystem.component.TextInputField
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.common.SignInResult
import kotlinx.coroutines.launch

private const val SIGN_IN_CODE_LENGTH = 6

/** Signs in to the bug-report site as [identity] by the code the site shows. */
@Composable
internal fun ReportSignInDialog(
    identity: String,
    approve: suspend (code: String) -> SignInResult,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf("") }
    // Not saved: a request cut off by recreating the screen must not leave the dialog locked.
    var busy by remember { mutableStateOf(false) }
    var done by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val canSubmit = !busy && code.length == SIGN_IN_CODE_LENGTH

    fun submit() {
        if (!canSubmit) return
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
                SignInResult.NotFound -> error = "Код не подошёл или устарел — обновите его на сайте."
                SignInResult.NotInFamily -> error = "Войти можно только с устройства, которое в семье."
                SignInResult.RateLimited -> error = "Слишком много попыток. Подождите минуту и попробуйте снова."
                SignInResult.ServerError -> error = "Сервер не смог подтвердить вход. Попробуйте позже."
                SignInResult.Offline -> error = "Нет связи с сервером. Проверьте интернет и попробуйте ещё раз."
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = { MtIcon(if (done) "check_circle" else "login") },
        title = { Text(if (done) "Вход подтверждён" else "Вход на сайт отчётов") },
        text = {
            MtFieldEscape { escape ->
                Column(escape) {
                    if (done) {
                        Text("Вернитесь в браузер — страница обновится сама.")
                    } else {
                        Text("Введите код с сайта. Отчёты будут подписаны: $identity.")
                        TextInputField(
                            icon = "password",
                            value = code,
                            onValueChange = { input ->
                                code = input.uppercase().filter { it.isLetterOrDigit() }.take(SIGN_IN_CODE_LENGTH)
                                error = null
                            },
                            placeholder = "Код с сайта",
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Ascii,
                            ),
                            isError = error != null,
                            modifier = Modifier.padding(top = Spacing.space3),
                        )
                    }
                    error?.let {
                        Text(it, color = MonetaTheme.colors.error, modifier = Modifier.padding(top = Spacing.space2))
                    }
                }
            }
        },
        confirmButton = {
            if (done) {
                MtButton("Готово", onDismiss, variant = ButtonVariant.Text)
            } else {
                MtButton(if (busy) "Входим…" else "Войти", ::submit, variant = ButtonVariant.Text, enabled = canSubmit)
            }
        },
        dismissButton = if (done) null else ({ MtButton("Отмена", onDismiss, variant = ButtonVariant.Text, enabled = !busy) }),
    )
}
