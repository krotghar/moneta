package app.moneta.web

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtWindowLayout
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.format.groupThousands
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.sync.client.web.WebSignInNote
import app.moneta.sync.client.web.WebSignInProblem
import app.moneta.sync.client.web.WebTabState
import app.moneta.sync.client.web.formatWebCode
import kotlin.time.Clock
import kotlinx.coroutines.delay

private const val SKELETON_ROWS = 18

// How long the server keeps a code (`CodeLogins.TTL_MILLIS`), and how far a browser clock may lag for the countdown to
// be shown still: with more left than that the clock is wrong.
private const val CODE_LIFETIME_MILLIS = 10 * 60_000L
private const val CLOCK_SLACK_MILLIS = 30_000L

private val loadingSections = listOf(
    "receipt_long" to "Операции",
    "account_balance_wallet" to "Счета",
    "donut_large" to "Бюджет",
    "bar_chart" to "Аналитика",
    "menu" to "Ещё",
)

/** Everything the tab shows before (and instead of) the app. */
@Composable
internal fun WebGate(state: WebTabState, onRetry: () -> Unit) {
    MonetaTheme {
        MtWindowLayout(Modifier.fillMaxSize()) {
            val wide = isWideLayout()
            when {
                wide && state is WebTabState.SignIn -> WideSignIn(state, onRetry)
                wide && state is WebTabState.Loading -> WideLoading(state, onRetry)
                else -> CenteredGate(state, onRetry)
            }
        }
    }
}

@Composable
private fun CenteredGate(state: WebTabState, onRetry: () -> Unit) {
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

@Composable
private fun SignIn(state: WebTabState.SignIn, onRetry: () -> Unit) {
    val colors = MonetaTheme.colors
    Title("Вход в moneta")
    SignInNote(state.note)
    val code = state.code
    if (code != null) {
        Code(code)
        Body("Откройте moneta на телефоне → Ещё → Войти в веб-версию и введите код")
        CodeProblem(state.problem)
    } else {
        NoCode(state.problem, onRetry)
    }
}

@Composable
private fun WideSignIn(state: WebTabState.SignIn, onRetry: () -> Unit) {
    val colors = MonetaTheme.colors
    Box(Modifier.fillMaxSize().background(colors.surface).verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(Spacing.space6),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Logo(26.sp)
            SignInNote(state.note)
            val code = state.code
            if (code != null) {
                Code(code)
                Column {
                    Step("1. Откройте moneta на телефоне")
                    Step("2. «Ещё» → «Войти в веб-версию»")
                    Step("3. Введите этот код")
                }
                CodeProblem(state.problem)
                Box(Modifier.widthIn(max = 360.dp)) {
                    ForeignComputerNote(state.expiresAt)
                }
            } else {
                NoCode(state.problem, onRetry)
            }
        }
    }
}

@Composable
private fun SignInNote(note: WebSignInNote?) {
    when (note) {
        WebSignInNote.Revoked -> Body("Вход отозван с телефона", color = MonetaTheme.colors.error)
        WebSignInNote.Duplicate -> Body("moneta уже открыта в другой вкладке. Чтобы работать и здесь, войдите заново")
        null -> Unit
    }
}

@Composable
private fun Code(code: String) {
    Text(
        formatWebCode(code),
        style = MonetaTheme.typography.displayLarge.copy(fontSize = 64.sp, letterSpacing = 4.sp),
        fontWeight = FontWeight.Medium,
        color = MonetaTheme.colors.onSurface,
    )
}

/**
 * How long the code works, while it does, and what to do on someone else's computer. The clock is read here, so only
 * this line is redrawn every second.
 */
@Composable
private fun ForeignComputerNote(expiresAt: Long?) {
    var left by remember(expiresAt) { mutableLongStateOf(millisLeft(expiresAt)) }
    LaunchedEffect(expiresAt) {
        while (left > 0) {
            // Up to the next whole second of what is left.
            delay((left - 1) % 1000 + 1)
            left = millisLeft(expiresAt)
        }
    }
    val countdown = if (left in 1..CODE_LIFETIME_MILLIS + CLOCK_SLACK_MILLIS) "Код действует ещё ${countdownText(left)}. " else ""
    Body("${countdown}На чужом компьютере после работы нажмите «Выйти».")
}

// [expiresAt] is by the server clock; a browser clock that is off shifts the countdown, the sign-in does not depend on it.
private fun millisLeft(expiresAt: Long?): Long = if (expiresAt == null) 0 else expiresAt - Clock.System.now().toEpochMilliseconds()

/** `4:32`; a started second counts. */
private fun countdownText(millis: Long): String {
    val seconds = (millis + 999) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

@Composable
private fun Step(text: String) {
    Text(text, style = MonetaTheme.typography.bodyLarge.copy(lineHeight = 28.sp), color = MonetaTheme.colors.onSurface)
}

/** What went wrong while the code is on the screen: it goes on being checked. */
@Composable
private fun CodeProblem(problem: WebSignInProblem?) {
    val color = MonetaTheme.colors.error
    when (problem) {
        WebSignInProblem.Offline -> Body("Нет связи с сервером, пробуем снова…", color = color)
        WebSignInProblem.ServerError -> Body("Сервер не отвечает, пробуем снова…", color = color)
        else -> Unit
    }
}

@Composable
private fun NoCode(problem: WebSignInProblem?, onRetry: () -> Unit) {
    val colors = MonetaTheme.colors
    if (problem == null) {
        CircularProgressIndicator(color = colors.primary)
        return
    }
    val expired = problem == WebSignInProblem.Expired
    Body(
        when (problem) {
            WebSignInProblem.Expired -> "Код устарел"
            WebSignInProblem.Offline -> "Нет связи с сервером"
            else -> "Сервер не отвечает"
        },
        color = if (expired) colors.onSurfaceVariant else colors.error,
    )
    MtButton(if (expired) "Новый код" else "Повторить", onRetry)
}

@Composable
private fun Loading(state: WebTabState.Loading, onRetry: () -> Unit) {
    val colors = MonetaTheme.colors
    Title("Загружаем данные семьи…")
    val problem = state.problem
    if (problem != null) {
        LoadingProblem(problem, onRetry)
    } else {
        LinearProgressIndicator(Modifier.widthIn(min = 240.dp), color = colors.primary)
        if (state.received > 0) Body(receivedText(state.received))
    }
}

@Composable
private fun LoadingProblem(problem: WebSignInProblem, onRetry: () -> Unit) {
    Body(
        when (problem) {
            WebSignInProblem.Offline -> "Не удалось загрузить: нет связи с сервером"
            WebSignInProblem.ServerError -> "Не удалось загрузить: сервер не отвечает"
            else -> "Не удалось загрузить данные"
        },
        color = MonetaTheme.colors.error,
    )
    MtButton("Повторить", onRetry)
}

/** The frame of the app to come: the side panel with its sections and rows in place of the data, none of it moving. */
@Composable
private fun WideLoading(state: WebTabState.Loading, onRetry: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(Modifier.fillMaxSize().background(colors.surface)) {
        LoadingSidePanel()
        Column(Modifier.weight(1f).fillMaxHeight()) {
            val problem = state.problem
            Row(
                Modifier.padding(start = 18.dp, end = 18.dp, top = 13.dp, bottom = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Загружаем данные семьи",
                    Modifier.alignByBaseline(),
                    style = MonetaTheme.typography.titleLarge.copy(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface,
                )
                if (problem == null && state.received > 0) {
                    Text(
                        receivedText(state.received),
                        Modifier.alignByBaseline(),
                        style = MonetaTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (problem != null) {
                Column(
                    Modifier.fillMaxSize().padding(Spacing.space6),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.space4, Alignment.CenterVertically),
                ) {
                    LoadingProblem(problem, onRetry)
                }
            } else {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 14.dp).height(4.dp),
                    color = colors.primary,
                    trackColor = colors.surfaceContainerHighest,
                )
                LazyColumn(Modifier.weight(1f), userScrollEnabled = false) {
                    items(SKELETON_ROWS) { SkeletonRow(it) }
                }
            }
        }
    }
}

@Composable
private fun LoadingSidePanel() {
    val colors = MonetaTheme.colors
    val size = LocalWindowLayout.current.size ?: WideSize.Compact
    val compact = size == WideSize.Compact
    Row(Modifier.fillMaxHeight().background(colors.surfaceContainerLow)) {
        Column(
            Modifier
                .width(size.sidebarWidth - 1.dp)
                .fillMaxHeight()
                .padding(start = if (compact) 8.dp else 10.dp, end = if (compact) 8.dp else 10.dp, top = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (!compact) {
                Box(Modifier.padding(start = 10.dp, bottom = 12.dp)) { Logo(19.sp) }
            }
            Skeleton(Modifier.padding(bottom = 10.dp).fillMaxWidth().height(38.dp))
            loadingSections.forEach { (icon, name) ->
                Row(
                    Modifier.fillMaxWidth().height(34.dp).padding(horizontal = if (compact) 0.dp else 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, if (compact) Alignment.CenterHorizontally else Alignment.Start),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MtIcon(icon, contentDescription = name.takeIf { compact }, size = 20.dp, tint = colors.onSurfaceVariant)
                    if (!compact) Text(name, style = MonetaTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.surfaceContainerHighest))
    }
}

/** Five columns of an operation; the widths of the two texts differ from row to row. */
@Composable
private fun SkeletonRow(index: Int) {
    Column {
        Row(
            Modifier.fillMaxWidth().height(35.dp).padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Skeleton(Modifier.width(50.dp).height(12.dp))
            Box(Modifier.weight(1f)) { Skeleton(Modifier.fillMaxWidth((50 + index * 37 % 45) / 100f).height(12.dp)) }
            Box(Modifier.weight(1.2f)) { Skeleton(Modifier.fillMaxWidth((40 + index * 53 % 50) / 100f).height(12.dp)) }
            Box(Modifier.width(110.dp)) { Skeleton(Modifier.fillMaxWidth(0.8f).height(12.dp)) }
            Skeleton(Modifier.width(100.dp).height(12.dp))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(MonetaTheme.colors.surfaceContainerHighest))
    }
}

@Composable
private fun Skeleton(modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(MonetaTheme.colors.surfaceContainerHigh))
}

@Composable
private fun Logo(size: TextUnit) {
    val colors = MonetaTheme.colors
    Text(
        buildAnnotatedString {
            append("moneta")
            withStyle(SpanStyle(color = colors.primary)) { append(".") }
        },
        style = MonetaTheme.typography.titleLarge.copy(fontSize = size, lineHeight = size * 1.4f, fontWeight = FontWeight.Bold),
        color = colors.onSurface,
    )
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
