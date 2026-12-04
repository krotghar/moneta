package app.moneta.feature.reconcile.ui.picker

import androidx.compose.runtime.Composable

/** The chosen statement file. */
internal class PickedFile(val name: String, val bytes: ByteArray)

/** System file chooser for the statement; a cancelled choice calls nothing. */
internal interface StatementFilePicker {
    fun pick()
}

/** [onError] is called when the chosen file cannot be read. */
@Composable
internal expect fun rememberStatementFilePicker(onPicked: (PickedFile) -> Unit, onError: () -> Unit): StatementFilePicker
