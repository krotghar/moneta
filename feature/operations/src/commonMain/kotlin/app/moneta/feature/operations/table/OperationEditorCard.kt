package app.moneta.feature.operations.table

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.Key
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.model.operation.OperationId
import app.moneta.core.navigation.Navigator
import app.moneta.feature.operations.entry.EntryScreen
import app.moneta.feature.operations.entry.EntryTarget
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

/**
 * The form of an operation for the card of another section on a wide window, with the undo of the operations table.
 * [onClose] comes after a save, a cancel and a deletion: the operation may be gone. Give every operation a
 * `ViewModelStoreOwner` of its own, as the card layout does.
 */
@Composable
fun OperationEditorCard(navigator: Navigator, operationId: String, onClose: () -> Unit) {
    val edits = koinInject<OperationEdits>()
    // Right after a save its step is not in the history yet: the shell would take back the edit before it.
    MtShortcuts { it.key == Key.Z && it.command && edits.undoAfterWrites() }
    EntryScreen(navigator, EntryTarget.Edit(OperationId(Uuid.parse(operationId))), onClose = onClose, journal = edits.forms)
}
