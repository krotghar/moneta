package app.moneta.feature.update.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.DialogSystemBars
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.dashedBorder
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Radius
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.feature.update.UpdateController
import app.moneta.feature.update.UpdateInfo
import app.moneta.feature.update.UpdatePlatform
import app.moneta.feature.update.UpdateSheetPage
import app.moneta.feature.update.UpdateState
import app.moneta.feature.update.formatMegabytes
import app.moneta.feature.update.percentText
import app.moneta.feature.update.sheetPage
import app.moneta.feature.update.sheetSubtitle
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.koinInject
import kotlin.time.Clock

/** The update sheet over the app: shown while the controller wants it and the state has a page for it. */
@Composable
fun UpdateSheetHost() {
    val controller = koinInject<UpdateController>()
    val platform = koinInject<UpdatePlatform>()
    val clock = koinInject<Clock>()
    LifecycleResumeEffect(controller) {
        controller.onResumed()
        onPauseOrDispose { controller.onPaused() }
    }
    val state by controller.state.collectAsState()
    val visible by controller.sheetVisible.collectAsState()
    val page = sheetPage(state)
    if (visible && page != null) {
        val today = clock.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
        UpdateSheet(
            page = page,
            state = state,
            currentName = platform.currentVersionName(),
            today = today,
            actions = SheetActions(
                onDismiss = if (page == UpdateSheetPage.Available) controller::later else controller::hideSheet,
                later = controller::later,
                update = controller::update,
                cancelDownload = controller::cancelDownload,
                hide = controller::hideSheet,
                closeFailure = controller::closeFailure,
                openSettings = controller::openPermissionSettings,
            ),
        )
    }
}

private class SheetActions(
    val onDismiss: () -> Unit,
    val later: () -> Unit,
    val update: () -> Unit,
    val cancelDownload: () -> Unit,
    val hide: () -> Unit,
    val closeFailure: () -> Unit,
    val openSettings: () -> Unit,
)

private fun infoOf(state: UpdateState): UpdateInfo? = when (state) {
    is UpdateState.Available -> state.info
    is UpdateState.Downloading -> state.info
    is UpdateState.DownloadFailed -> state.info
    is UpdateState.ReadyToInstall -> state.info
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpdateSheet(
    page: UpdateSheetPage,
    state: UpdateState,
    currentName: String?,
    today: kotlinx.datetime.LocalDate,
    actions: SheetActions,
) {
    val colors = MonetaTheme.colors
    ModalBottomSheet(
        onDismissRequest = actions.onDismiss,
        shape = MtShapes.sheet,
        containerColor = colors.surfaceContainerLow,
        scrimColor = colors.scrim,
    ) {
        DialogSystemBars()
        Column(
            Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.space4).padding(bottom = Spacing.space4),
            verticalArrangement = Arrangement.spacedBy(Spacing.space3),
        ) {
            val info = infoOf(state)
            when (page) {
                UpdateSheetPage.Available -> if (info != null) AvailablePage(info, currentName, today, actions)
                UpdateSheetPage.Downloading -> if (state is UpdateState.Downloading) DownloadingPage(state, currentName, today, actions)
                UpdateSheetPage.HashMismatch -> FailurePage(
                    icon = "gpp_bad",
                    title = "Файл не прошёл проверку",
                    text = "Контрольная сумма скачанного файла не совпала с опубликованной — ставить его небезопасно. " +
                        "Файл удалён, приложение не изменилось. Скачайте ещё раз; если ошибка повторится, файл на " +
                        "сервере повреждён или подменён.",
                    retry = "Скачать заново",
                    actions = actions,
                )
                UpdateSheetPage.DownloadError -> FailurePage(
                    icon = "cloud_off",
                    title = "Загрузка прервалась",
                    text = "Нет связи с сервером обновлений. Проверьте интернет и попробуйте ещё раз — приложение не изменилось.",
                    retry = "Повторить",
                    actions = actions,
                )
                UpdateSheetPage.Permission -> PermissionPage(actions)
            }
        }
    }
}

@Composable
private fun Header(info: UpdateInfo, currentName: String?, today: kotlinx.datetime.LocalDate) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Доступна версия ${info.versionName}", style = typography.titleLarge, color = colors.onSurface)
        val subtitle = sheetSubtitle(currentName, info, today)
        if (subtitle.isNotEmpty()) Text(subtitle, style = typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun WhatsNew(changes: List<String>) {
    if (changes.isEmpty()) return
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
        Text("Что нового", style = typography.labelLarge, color = colors.onSurfaceVariant)
        changes.forEach { change ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                Text("•", style = typography.bodyMedium, color = colors.onSurface)
                Text(change, style = typography.bodyMedium, color = colors.onSurface)
            }
        }
    }
}

@Composable
private fun Buttons(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = Spacing.space1),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun AvailablePage(info: UpdateInfo, currentName: String?, today: kotlinx.datetime.LocalDate, actions: SheetActions) {
    val colors = MonetaTheme.colors
    Header(info, currentName, today)
    WhatsNew(info.changes)
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.Top) {
        MtIcon("verified_user", size = 16.dp, tint = colors.onSurfaceVariant)
        Text(
            "Скачаем с вашего сервера и проверим файл перед установкой. Данные приложения сохранятся.",
            style = MonetaTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
    Buttons {
        MtButton("Позже", actions.later, variant = ButtonVariant.Text)
        MtButton("Обновить", actions.update, icon = "download")
    }
}

@Composable
private fun DownloadingPage(state: UpdateState.Downloading, currentName: String?, today: kotlinx.datetime.LocalDate, actions: SheetActions) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    Header(state.info, currentName, today)
    WhatsNew(state.info.changes)
    val total = state.totalBytes?.takeIf { it > 0 }
    val barModifier = Modifier.fillMaxWidth().height(8.dp)
    if (total != null) {
        LinearProgressIndicator(
            progress = { (state.receivedBytes.toFloat() / total).coerceIn(0f, 1f) },
            modifier = barModifier,
            color = colors.primary,
            trackColor = colors.surfaceContainerHighest,
        )
    } else {
        LinearProgressIndicator(modifier = barModifier, color = colors.primary, trackColor = colors.surfaceContainerHighest)
    }
    val numbers = typography.bodyMedium.copy(fontFeatureSettings = "tnum")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val text = if (total != null) {
            "Скачано ${formatMegabytes(state.receivedBytes)} из ${formatMegabytes(total)} МБ"
        } else {
            "Скачано ${formatMegabytes(state.receivedBytes)} МБ"
        }
        Text(text, style = numbers, color = colors.onSurface)
        if (total != null) Text(percentText(state.receivedBytes, total), style = numbers, color = colors.onSurfaceVariant)
    }
    Text(
        "Можно закрыть лист — скачивание продолжится, пока приложение открыто. Установку предложим, когда файл будет готов.",
        style = typography.bodySmall,
        color = colors.onSurfaceVariant,
    )
    Buttons {
        MtButton("Отменить", actions.cancelDownload, variant = ButtonVariant.Text)
        MtButton("Скрыть", actions.hide, variant = ButtonVariant.Tonal)
    }
}

@Composable
private fun FailurePage(icon: String, title: String, text: String, retry: String, actions: SheetActions) {
    val colors = MonetaTheme.colors
    MtIcon(icon, size = 32.dp, tint = colors.error)
    Text(title, style = MonetaTheme.typography.titleLarge, color = colors.onSurface)
    Text(text, style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    Buttons {
        MtButton("Закрыть", actions.closeFailure, variant = ButtonVariant.Text)
        MtButton(retry, actions.update, icon = "refresh")
    }
}

@Composable
private fun PermissionPage(actions: SheetActions) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    MtIcon("install_mobile", size = 32.dp, tint = colors.primary)
    Text("Разрешите установку", style = typography.titleLarge, color = colors.onSurface)
    Text(
        "Обновление ставится не из Google Play, поэтому Android один раз попросит разрешить moneta устанавливать " +
            "приложения. Включите переключатель и вернитесь — установка продолжится.",
        style = typography.bodyMedium,
        color = colors.onSurfaceVariant,
    )
    Box(
        Modifier
            .fillMaxWidth()
            .dashedBorder(1.dp, colors.outlineVariant, RoundedCornerShape(Radius.md))
            .padding(horizontal = Spacing.space4, vertical = Spacing.space3)
            .clearAndSetSemantics {},
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.space3)) {
            Text(
                "Разрешить установку из этого источника",
                style = typography.bodyLarge,
                color = colors.onSurface,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = true, onCheckedChange = null)
        }
    }
    Text(
        "Так это выглядит в настройках Android. Разрешение можно выключить в любой момент.",
        style = typography.bodySmall,
        color = colors.onSurfaceVariant,
    )
    Buttons {
        MtButton("Отмена", actions.hide, variant = ButtonVariant.Text)
        MtButton("Открыть настройки", actions.openSettings, icon = "open_in_new")
    }
}
