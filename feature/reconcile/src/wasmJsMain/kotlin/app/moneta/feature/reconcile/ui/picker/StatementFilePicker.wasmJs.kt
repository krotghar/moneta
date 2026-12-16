package app.moneta.feature.reconcile.ui.picker

import androidx.compose.runtime.Composable

// No statement file picker in the browser yet: [StatementFilePicker.pick] does nothing.
@Composable
internal actual fun rememberStatementFilePicker(onPicked: (PickedFile) -> Unit, onError: () -> Unit): StatementFilePicker =
    object : StatementFilePicker {
        override fun pick() = Unit
    }
