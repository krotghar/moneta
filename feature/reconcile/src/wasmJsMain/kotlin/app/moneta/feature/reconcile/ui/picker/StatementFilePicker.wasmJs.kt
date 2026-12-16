package app.moneta.feature.reconcile.ui.picker

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlin.js.JsAny
import kotlin.js.Promise
import kotlinx.coroutines.await
import kotlinx.coroutines.launch

@Composable
internal actual fun rememberStatementFilePicker(onPicked: (PickedFile) -> Unit, onError: () -> Unit): StatementFilePicker {
    val currentPicked by rememberUpdatedState(onPicked)
    val currentError by rememberUpdatedState(onError)
    val scope = rememberCoroutineScope()
    return remember(scope) {
        object : StatementFilePicker {
            override fun pick() = openFileChooser { file ->
                scope.launch {
                    val picked = runCatching { PickedFile(fileName(file), readBytes(file)) }.getOrNull()
                    if (picked == null) currentError() else currentPicked(picked)
                }
            }
        }
    }
}

private suspend fun readBytes(file: JsAny): ByteArray {
    val buffer = arrayBuffer(file).await<JsAny>()
    val view = int8View(buffer)
    return ByteArray(byteLength(view)) { byteAt(view, it) }
}

// The input is never attached to the page: click() on a detached input still opens the chooser in a user gesture.
// No `accept`: a mobile browser turns it into a MIME filter, and the bank's .xls often comes as octet-stream or text/xml;
// whether the file is a statement is checked by the parser.
private fun openFileChooser(onFile: (JsAny) -> Unit): Unit = js(
    """{
    const input = document.createElement('input');
    input.type = 'file';
    input.onchange = () => { if (input.files.length > 0) onFile(input.files[0]); };
    input.click();
}""",
)

private fun fileName(file: JsAny): String = js("file.name")
private fun arrayBuffer(file: JsAny): Promise<JsAny> = js("file.arrayBuffer()")
private fun int8View(buffer: JsAny): JsAny = js("new Int8Array(buffer)")
private fun byteLength(view: JsAny): Int = js("view.length")
private fun byteAt(view: JsAny, index: Int): Byte = js("view[index]")
