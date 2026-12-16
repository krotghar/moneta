package app.moneta.web

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.format.groupThousands
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.sync.client.web.WebSignInNote
import app.moneta.sync.client.web.WebSignInProblem
import app.moneta.sync.client.web.WebTabState
import app.moneta.sync.client.web.formatWebCode

/** Everything the tab shows before (and instead of) the app. */
@Composable
internal fun WebGate(state: WebTabState, onRetry: () -> Unit) {
    MonetaTheme {
        val colors = MonetaTheme.colors
        Box(Modifier.fillMaxSize().background(colors.surface).padding(Spacing.space6), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 480.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.space4),
            ) {
                when (state) {
                    WebTabState.Starting, WebTabState.Ready -> CircularProgressIndicator(color = colors.primary)
                    is WebTabState.SignIn -> SignIn(state, onRetry)
                    is WebTabState.Loading -> Loading(state, onRetry)
                    WebTabState.Outdated -> Outdated()
                    WebTabState.Failed -> Failed()
                }
            }
        }
    }
}

@Composable
private fun SignIn(state: WebTabState.SignIn, onRetry: () -> Unit) {
    val colors = MonetaTheme.colors
    Title("Вход в moneta")
    when (state.note) {
        WebSignInNote.Revoked -> Body("Вход отозван с телефона", color = colors.error)
        WebSignInNote.Duplicate -> Body("moneta уже открыта в другой вкладке. Чтобы работать и здесь, войдите заново")
        null -> Unit
    }
    val code = state.code
    when {
        code != null -> {
            Text(
                formatWebCode(code),
                style = MonetaTheme.typography.displayLarge.copy(fontSize = 64.sp, letterSpacing = 4.sp),
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
            Body("Откройте moneta на телефоне → Ещё → Войти в веб-версию и введите код")
            when (state.problem) {
                WebSignInProblem.Offline -> Body("Нет связи с сервером, пробуем снова…", color = colors.error)
                WebSignInProblem.ServerError -> Body("Сервер не отвечает, пробуем снова…", color = colors.error)
                else -> Unit
            }
        }
        state.problem == null -> CircularProgressIndicator(color = colors.primary)
        else -> {
            val expired = state.problem == WebSignInProblem.Expired
            Body(
                when (state.problem) {
                    WebSignInProblem.Expired -> "Код устарел"
                    WebSignInProblem.Offline -> "Нет связи с сервером"
                    else -> "Сервер не отвечает"
                },
                color = if (expired) colors.onSurfaceVariant else colors.error,
            )
            MtButton(if (expired) "Новый код" else "Повторить", onRetry)
        }
    }
}

@Composable
private fun Loading(state: WebTabState.Loading, onRetry: () -> Unit) {
    val colors = MonetaTheme.colors
    Title("Загружаем данные семьи…")
    val problem = state.problem
    if (problem != null) {
        Body(
            when (problem) {
                WebSignInProblem.Offline -> "Не удалось загрузить: нет связи с сервером"
                WebSignInProblem.ServerError -> "Не удалось загрузить: сервер не отвечает"
                else -> "Не удалось загрузить данные"
            },
            color = colors.error,
        )
        MtButton("Повторить", onRetry)
    } else {
        LinearProgressIndicator(Modifier.widthIn(min = 240.dp), color = colors.primary)
        if (state.received > 0) Body(receivedText(state.received))
    }
}

@Composable
private fun Outdated() {
    MtIcon("system_update", contentDescription = null, tint = MonetaTheme.colors.primary, modifier = Modifier.size(48.dp))
    Title("Обновите страницу")
    Body("Вышла новая версия moneta. Обновите страницу, чтобы продолжить.")
    MtButton("Обновить", ::reloadPage)
}

@Composable
private fun Failed() {
    Title("Не удалось открыть moneta")
    Body("Обновите страницу; если не поможет — нужен свежий браузер: Chrome, Firefox или Safari 18.2 и новее.")
    MtButton("Обновить", ::reloadPage)
}

internal fun receivedText(n: Int): String =
    "${ruPlural(n, "получена", "получено", "получено")} ${groupThousands(n.toString())} " +
        ruPlural(n, "запись", "записи", "записей")

@Composable
private fun Title(text: String) {
    Text(text, style = MonetaTheme.typography.headlineSmall, color = MonetaTheme.colors.onSurface, textAlign = TextAlign.Center)
}

@Composable
private fun Body(text: String, color: Color = MonetaTheme.colors.onSurfaceVariant) {
    Text(text, style = MonetaTheme.typography.bodyLarge, color = color, textAlign = TextAlign.Center)
}

private fun reloadPage(): Unit = js("window.location.reload()")
