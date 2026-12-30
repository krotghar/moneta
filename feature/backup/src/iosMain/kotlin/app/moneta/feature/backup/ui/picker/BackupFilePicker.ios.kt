package app.moneta.feature.backup.ui.picker

import androidx.compose.runtime.Composable
import app.moneta.feature.backup.model.ExportTarget
import app.moneta.feature.backup.model.RestoreSource

// The files are chosen in the native shell.
@Composable
internal actual fun rememberBackupFilePicker(
    onExportTarget: (ExportTarget) -> Unit,
    onRestoreSource: (RestoreSource) -> Unit,
): BackupFilePicker = error("The backup screen of iOS is IosBackupScreen")
