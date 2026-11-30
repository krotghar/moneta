package app.moneytracker.feature.backup.ui.picker

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import app.moneytracker.feature.backup.model.BackupFileFormat
import app.moneytracker.feature.backup.model.ExportTarget
import app.moneytracker.feature.backup.model.RestoreSource

@Composable
internal actual fun rememberBackupFilePicker(
    onExportTarget: (ExportTarget) -> Unit,
    onRestoreSource: (RestoreSource) -> Unit,
): BackupFilePicker {
    val currentExport by rememberUpdatedState(onExportTarget)
    val currentRestore by rememberUpdatedState(onRestoreSource)
    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BackupFileFormat.MIME_TYPE),
    ) { uri: Uri? -> if (uri != null) currentExport(ExportTarget.Document(uri.toString())) }
    // "*/*": Downloads and Drive often report a .sqlite file as application/octet-stream; whether the
    // file is ours is checked by prepareRestore.
    val openDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? -> if (uri != null) currentRestore(RestoreSource(uri.toString())) }
    return remember(createDocument, openDocument) {
        object : BackupFilePicker {
            override fun pickExportTarget(suggestedName: String) = createDocument.launch(suggestedName)
            override fun pickRestoreSource() = openDocument.launch(arrayOf("*/*"))
        }
    }
}
