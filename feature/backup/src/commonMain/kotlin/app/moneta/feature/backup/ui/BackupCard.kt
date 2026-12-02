package app.moneta.feature.backup.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.feature.backup.settings.BackupUiState
import app.moneta.feature.backup.settings.LastExport
import app.moneta.feature.backup.ui.format.formatBackupDate
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackupCard(
    lastExport: LastExport,
    state: BackupUiState,
    timeZone: TimeZone,
    today: LocalDate,
    onExport: () -> Unit,
    onRestore: () -> Unit,
    onDismissStatus: () -> Unit,
    modifier: Modifier = Modifier,
    restoreBlocked: Boolean = false,
) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    val busy = state.isBusy
    val status = state.toStatus(timeZone, today)
    Column(
        modifier
            .padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space1)
            .fillMaxWidth()
            .clip(MtShapes.md)
            .background(colors.surfaceContainerLow)
            .padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space3),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space3)) {
            MtIcon("backup", tint = colors.primary)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val title = when (lastExport) {
                    LastExport.Loading -> null
                    LastExport.Never -> "Копий ещё не было"
                    is LastExport.At -> "Последняя копия — ${formatBackupDate(lastExport.time, timeZone, today)}"
                }
                if (title != null) Text(text = title, style = typography.titleSmall, color = colors.onSurface)
                Text(
                    text = "Файл хранится там, куда вы его сохранили; в приложении копий нет.",
                    style = typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
            verticalArrangement = Arrangement.spacedBy(Spacing.space2),
        ) {
            MtButton("Сохранить копию", onExport, icon = "upload_file", enabled = !busy)
            MtButton("Восстановить", onRestore, variant = ButtonVariant.Outlined, icon = "restore", enabled = !busy && !restoreBlocked)
        }
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            if (status != null) BackupStatusView(status, onDismissStatus)
        }
        Text(
            text = if (restoreBlocked) {
                "Восстановление недоступно, пока устройство в семье: общие данные хранит сервер. Сначала выйдите из семьи."
            } else {
                "Восстановление заменит все данные на устройстве данными из файла. Перед заменой спросим подтверждение."
            },
            style = typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun BackupStatusView(status: BackupStatus, onDismiss: () -> Unit) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    when (status) {
        is BackupStatus.Progress -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = colors.primary,
                trackColor = colors.surfaceContainerHighest,
            )
            Text(status.text, style = typography.bodySmall, color = colors.onSurfaceVariant)
        }
        is BackupStatus.Success -> StatusRow(
            icon = MtIcons.POSTED,
            iconTint = colors.primary,
            text = status.text,
            textColor = colors.onSurface,
            onDismiss = onDismiss,
        )
        is BackupStatus.Error -> StatusRow(
            icon = MtIcons.ERROR,
            iconTint = colors.error,
            text = status.text,
            textColor = colors.error,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun StatusRow(
    icon: String,
    iconTint: Color,
    text: String,
    textColor: Color,
    onDismiss: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
            verticalAlignment = Alignment.Top,
        ) {
            MtIcon(icon, size = 20.dp, tint = iconTint)
            Text(text, style = MonetaTheme.typography.bodyMedium, color = textColor, modifier = Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            MtButton("Закрыть", onDismiss, variant = ButtonVariant.Text)
        }
    }
}
