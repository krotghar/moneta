package app.moneytracker.feature.backup.ui.picker

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import app.moneytracker.feature.backup.model.BackupFileFormat
import app.moneytracker.feature.backup.model.ExportTarget
import app.moneytracker.feature.backup.model.RestoreSource
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

@Composable
internal actual fun rememberBackupFilePicker(
    onExportTarget: (ExportTarget) -> Unit,
    onRestoreSource: (RestoreSource) -> Unit,
): BackupFilePicker {
    val currentExport by rememberUpdatedState(onExportTarget)
    val currentRestore by rememberUpdatedState(onRestoreSource)
    return remember {
        object : BackupFilePicker {
            override fun pickExportTarget(suggestedName: String) {
                val dialog = FileDialog(null as Frame?, "Сохранить копию", FileDialog.SAVE).apply {
                    file = suggestedName
                    isVisible = true
                }
                val chosen = chosenFile(dialog) ?: return
                currentExport(ExportTarget.Document(exportFile(chosen).absolutePath))
            }

            override fun pickRestoreSource() {
                val dialog = FileDialog(null as Frame?, "Восстановить из копии", FileDialog.LOAD).apply {
                    setFilenameFilter { _, name -> name.hasBackupExtension() }
                    isVisible = true
                }
                val chosen = chosenFile(dialog) ?: return
                currentRestore(RestoreSource(chosen.absolutePath))
            }
        }
    }
}

private fun chosenFile(dialog: FileDialog): File? {
    val name = dialog.file ?: return null
    return File(dialog.directory ?: return null, name)
}

private val extension = ".${BackupFileFormat.FILE_EXTENSION}"

private fun String.hasBackupExtension(): Boolean = endsWith(extension, ignoreCase = true)

/**
 * The file to write for the name typed in the save dialog: `.sqlite` is appended when missing, and when that
 * name is taken already (the dialog asked about the typed one only) a free `name-2.sqlite` is used.
 */
internal fun exportFile(chosen: File): File {
    if (chosen.name.hasBackupExtension()) return chosen
    val base = File(chosen.path + extension)
    if (!base.exists()) return base
    var counter = 2
    while (true) {
        val candidate = File("${chosen.path}-$counter$extension")
        if (!candidate.exists()) return candidate
        counter++
    }
}
