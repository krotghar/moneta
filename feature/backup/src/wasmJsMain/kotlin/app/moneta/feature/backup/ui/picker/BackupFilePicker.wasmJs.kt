package app.moneta.feature.backup.ui.picker

import androidx.compose.runtime.Composable
import app.moneta.feature.backup.model.ExportTarget
import app.moneta.feature.backup.model.RestoreSource

@Composable
internal actual fun rememberBackupFilePicker(
    onExportTarget: (ExportTarget) -> Unit,
    onRestoreSource: (RestoreSource) -> Unit,
): BackupFilePicker = object : BackupFilePicker {
    override fun pickExportTarget(suggestedName: String) = Unit
    override fun pickRestoreSource() = Unit
}
