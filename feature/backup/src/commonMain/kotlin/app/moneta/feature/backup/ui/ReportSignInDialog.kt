package app.moneta.feature.backup.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.TextInputField
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.common.SignInResult
import kotlinx.coroutines.launch

private const val SIGN_IN_CODE_LENGTH = 6

/**
 * Confirms signing in to the bug-report site as [identity]: by [requestId] from a `moneta://report-login` link, or by
 * the code the site shows when [requestId] is `null`.
 */
@Composable
fun ReportSignInDialog(
    identity: String,
    requestId: String?,
    approve: suspend (requestId: String?, code: String?) -> SignInResult,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf("") }
    var busy by rememberSaveable { mutableStateOf(false) }
    var done by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val byCode = requestId == null
    val canSubmit = !busy && (!byCode || code.length == SIGN_IN_CODE_LENGTH)

    fun submit() {
        if (!canSubmit) return
        busy = true
        error = null
        scope.launch {
            val result = approve(requestId, if (byCode) code else null)
            busy = false
            when (result) {
                SignInResult.Approved -> done = true
                SignInResult.NotFound -> error = if (byCode) "Код не подошёл или устарел — обновите его на сайте." else "Запрос на вход устарел — начните вход на сайте заново."
                SignInResult.NotInFamily -> error = "Войти можно только с устройства, которое в семье."
                SignInResult.Failed -> error = "Нет связи с сервером. Попробуйте ещё раз."
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = { MtIcon(if (done) "check_circle" else "bug_report") },
        title = { Text(if (done) "Вход подтверждён" else "Вход на сайт отчётов") },
        text = {
            Column {
                when {
                    done -> Text("Вернитесь в браузер — страница обновится сама.")
                    byCode -> {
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
                    else -> Text("Войти на сайт отчётов как $identity?")
                }
                error?.let {
                    Text(it, color = MonetaTheme.colors.error, modifier = Modifier.padding(top = Spacing.space2))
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
