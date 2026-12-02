package app.moneta.feature.backup.ui.picker

import androidx.compose.runtime.Composable
import app.moneta.feature.backup.model.ExportTarget
import app.moneta.feature.backup.model.RestoreSource

/** System file chooser for the backup file; a cancelled choice calls nothing. */
internal interface BackupFilePicker {
    fun pickExportTarget(suggestedName: String)
    fun pickRestoreSource()
}

@Composable
internal expect fun rememberBackupFilePicker(
    onExportTarget: (ExportTarget) -> Unit,
    onRestoreSource: (RestoreSource) -> Unit,
): BackupFilePicker
