package app.moneta.feature.reconcile.ui.picker

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal actual fun rememberStatementFilePicker(onPicked: (PickedFile) -> Unit, onError: () -> Unit): StatementFilePicker {
    val currentPicked by rememberUpdatedState(onPicked)
    val currentError by rememberUpdatedState(onError)
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    // "*/*": the bank's .xls often arrives as application/octet-stream or text/xml; whether the file is a statement is
    // checked by the parser.
    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: error("no stream")
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
                    PickedFile(name ?: uri.lastPathSegment.orEmpty(), bytes)
                }.getOrNull()
            }
            if (picked == null) currentError() else currentPicked(picked)
        }
    }
    return remember(openDocument) {
        object : StatementFilePicker {
            override fun pick() = openDocument.launch(arrayOf("*/*"))
        }
    }
}
