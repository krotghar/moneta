package app.moneta.feature.reconcile.ui.picker

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

@Composable
internal actual fun rememberStatementFilePicker(onPicked: (PickedFile) -> Unit, onError: () -> Unit): StatementFilePicker {
    val currentPicked by rememberUpdatedState(onPicked)
    val currentError by rememberUpdatedState(onError)
    val scope = rememberCoroutineScope()
    return remember(scope) {
        object : StatementFilePicker {
            override fun pick() {
                val dialog = FileDialog(null as Frame?, "Выписка банка", FileDialog.LOAD).apply {
                    setFilenameFilter { _, name -> name.hasStatementExtension() }
                    isVisible = true
                }
                val name = dialog.file ?: return
                val file = File(dialog.directory ?: return, name)
                scope.launch {
                    val bytes = withContext(Dispatchers.IO) { runCatching { file.readBytes() }.getOrNull() }
                    if (bytes == null) currentError() else currentPicked(PickedFile(file.name, bytes))
                }
            }
        }
    }
}

private fun String.hasStatementExtension(): Boolean = endsWith(".xls", ignoreCase = true) || endsWith(".xml", ignoreCase = true)
