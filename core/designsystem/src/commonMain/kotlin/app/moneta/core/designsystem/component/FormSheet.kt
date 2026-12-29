package app.moneta.core.designsystem.component

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import app.moneta.core.designsystem.theme.MonetaTheme
import kotlinx.coroutines.launch

internal const val UNSAVED_QUESTION = "Есть несохранённые правки"

/** «Есть несохранённые правки» with «Остаться» and «Не сохранять». */
@Composable
internal fun MtUnsavedDialog(onStay: () -> Unit, onDiscard: () -> Unit) {
    MtOrdinaryKeys()
    AlertDialog(
        onDismissRequest = onStay,
        title = { Text(UNSAVED_QUESTION, style = MonetaTheme.typography.titleMedium) },
        confirmButton = { WideButton("Остаться", onStay) },
        dismissButton = { WideButton("Не сохранять", onDiscard, style = WideButtonStyle.Text) },
    )
}

/**
 * [MtAdaptiveSheet] with a form: while [dirty] says something typed would be lost, a dismissal asks first and the sheet
 * stays where it is. [dirty] is read at the moment of the dismissal.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MtFormSheet(
    dirty: () -> Boolean,
    onDismissRequest: () -> Unit,
    wideStyle: SheetWideStyle = SheetWideStyle.Dialog,
    showDragHandle: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    var asking by remember { mutableStateOf(false) }
    val typed by rememberUpdatedState(dirty)
    val dismiss by rememberUpdatedState(onDismissRequest)
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { value ->
            val stays = value == SheetValue.Hidden && typed()
            if (stays) asking = true
            !stays
        },
    )
    MtAdaptiveSheet(
        onDismissRequest = {
            if (typed()) {
                asking = true
                scope.launch { sheetState.show() }
            } else {
                dismiss()
            }
        },
        wideStyle = wideStyle,
        sheetState = sheetState,
        showDragHandle = showDragHandle,
        content = content,
    )
    if (asking) {
        MtUnsavedDialog(
            onStay = { asking = false },
            onDiscard = {
                asking = false
                dismiss()
            },
        )
    }
}
