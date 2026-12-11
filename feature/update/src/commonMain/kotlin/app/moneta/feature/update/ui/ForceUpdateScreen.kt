package app.moneta.feature.update.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.dashedBorder
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Radius
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.feature.update.ForcedPage
import app.moneta.feature.update.UpdateController
import app.moneta.feature.update.UpdateInfo
import app.moneta.feature.update.UpdatePlatform
import app.moneta.feature.update.UpdateState
import app.moneta.feature.update.forcedMeta
import app.moneta.feature.update.forcedPage
import app.moneta.feature.update.forcedText
import app.moneta.feature.update.formatMegabytes
import app.moneta.feature.update.percentText
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.koinInject
import kotlin.time.Clock

/**
 * The whole app while the server requires a newer version: no navigation and no «Позже», only updating. Shown in
 * place of the app shell, so its own resume hook continues an install after the permission settings.
 */
@Composable
fun ForceUpdateScreen() {
    val controller = koinInject<UpdateController>()
    val platform = koinInject<UpdatePlatform>()
    val clock = koinInject<Clock>()
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(controller) {
        controller.onResumed()
        onPauseOrDispose { controller.onPaused() }
    }
    val state by controller.state.collectAsState()
    val today = clock.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
    val colors = MonetaTheme.colors
    val current = state
    val info = infoOf(current)
    val page = forcedPage(current)
    Column(Modifier.fillMaxSize().background(colors.surface).safeDrawingPadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.space6, vertical = Spacing.space6),
            verticalArrangement = Arrangement.spacedBy(Spacing.space4),
        ) {
            when (page) {
                ForcedPage.Update -> if (info != null) UpdatePage(info, platform.currentVersionName(), today)
                ForcedPage.Downloading -> if (current is UpdateState.Downloading) DownloadingPage(current)
                ForcedPage.Permission -> PermissionPage()
                ForcedPage.HashMismatch -> MessagePage(
                    icon = "gpp_bad",
                    error = true,
                    title = "Файл не прошёл проверку",
                    text = "Контрольная сумма скачанного файла не совпала с опубликованной — ставить его небезопасно. " +
                        "Файл удалён. Скачайте ещё раз; если ошибка повторится, файл на сервере повреждён или подменён.",
                )
                ForcedPage.DownloadError -> MessagePage(
                    icon = "cloud_off",
                    error = true,
                    title = "Загрузка прервалась",
                    text = "Нет связи с сервером обновлений. Проверьте интернет и попробуйте ещё раз — приложение не изменилось.",
                )
                ForcedPage.Checking -> MessagePage(
                    icon = "system_update",
                    error = false,
                    title = "Нужно обновить приложение",
                    text = forcedText(platform.currentVersionName()),
                )
            }
            if (page == ForcedPage.DownloadError || page == ForcedPage.HashMismatch) {
                Text(
                    "Пока приложение не обновлено, синхронизация с семьёй остановлена.",
                    style = MonetaTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Box(Modifier.fillMaxWidth().padding(start = Spacing.space6, end = Spacing.space6, bottom = Spacing.space6, top = Spacing.space4)) {
            val wide = Modifier.fillMaxWidth()
            when (page) {
                ForcedPage.Update -> MtButton("Обновить", controller::update, wide, icon = "download")
                ForcedPage.Downloading -> MtButton("Скачиваем…", {}, wide, enabled = false)
                ForcedPage.Permission -> MtButton("Открыть настройки", controller::openPermissionSettings, wide, icon = "open_in_new")
                ForcedPage.HashMismatch, ForcedPage.DownloadError -> MtButton("Повторить", controller::update, wide, icon = "refresh")
                ForcedPage.Checking -> MtButton(
                    "Повторить",
                    { scope.launch { controller.checkNow() } },
                    wide,
                    icon = "refresh",
                    enabled = current != UpdateState.Checking,
                )
            }
        }
    }
}

private fun infoOf(state: UpdateState): UpdateInfo? = when (state) {
    is UpdateState.Available -> state.info
    is UpdateState.Downloading -> state.info
    is UpdateState.DownloadFailed -> state.info
    is UpdateState.ReadyToInstall -> state.info
    else -> null
}

@Composable
private fun Hero(icon: String, error: Boolean) {
    val colors = MonetaTheme.colors
    val (container, content) = if (error) colors.errorContainer to colors.onErrorContainer else colors.primaryContainer to colors.onPrimaryContainer
    Box(
        Modifier.padding(top = Spacing.space6).size(64.dp).background(container, RoundedCornerShape(Radius.lg)),
        contentAlignment = Alignment.Center,
    ) { MtIcon(icon, size = 36.dp, tint = content) }
}

@Composable
private fun Title(text: String) {
    Text(text, style = MonetaTheme.typography.headlineSmall, color = MonetaTheme.colors.onSurface)
}

@Composable
private fun Body(text: String) {
    Text(text, style = MonetaTheme.typography.bodyMedium, color = MonetaTheme.colors.onSurfaceVariant)
}

@Composable
private fun WhatsNew(changes: List<String>) {
    if (changes.isEmpty()) return
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    Column(
        Modifier.fillMaxWidth().background(colors.surfaceContainerLow, RoundedCornerShape(Radius.lg)).padding(horizontal = Spacing.space4, vertical = Spacing.space3),
        verticalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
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
private fun UpdatePage(info: UpdateInfo, currentName: String?, today: LocalDate) {
    val colors = MonetaTheme.colors
    Hero("system_update", error = false)
    Title("Нужно обновить приложение")
    Body(forcedText(currentName))
    Text(forcedMeta(info, today), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    WhatsNew(info.changes)
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.Top) {
        MtIcon("verified_user", size = 16.dp, tint = colors.onSurfaceVariant)
        Text(
            "Скачаем с вашего сервера и проверим файл перед установкой.",
            style = MonetaTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun DownloadingPage(state: UpdateState.Downloading) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    Hero("downloading", error = false)
    Title("Скачиваем версию ${state.info.versionName}")
    Body("Не закрывайте приложение — установка начнётся, как только файл будет готов и проверен.")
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
    WhatsNew(state.info.changes)
}

@Composable
private fun PermissionPage() {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    Hero("install_mobile", error = false)
    Title("Разрешите установку")
    Body(
        "Обновление ставится не из Google Play, поэтому Android один раз попросит разрешить moneta устанавливать " +
            "приложения. Включите переключатель и вернитесь — установка продолжится.",
    )
    Box(
        Modifier
            .fillMaxWidth()
            .dashedBorder(1.dp, colors.outlineVariant, RoundedCornerShape(Radius.md))
            .padding(horizontal = Spacing.space4, vertical = Spacing.space3)
            .clearAndSetSemantics {},
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.space3)) {
            Text("Разрешить установку из этого источника", style = typography.bodyLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
            Switch(checked = true, onCheckedChange = null)
        }
    }
    Text("Так это выглядит в настройках Android.", style = typography.bodySmall, color = colors.onSurfaceVariant)
}

@Composable
private fun MessagePage(icon: String, error: Boolean, title: String, text: String) {
    Hero(icon, error)
    Title(title)
    Body(text)
}
