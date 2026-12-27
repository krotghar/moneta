package app.moneta.feature.operations.deletion

import app.moneta.core.model.operation.OperationId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** The one point where an operation is deleted from the UI, with the «Вернуть» snackbar. */
interface OperationDeletion {
    /** Deleted operation whose «Вернуть» snackbar is due; `null` when there is none. */
    val pending: StateFlow<OperationId?>

    /** Texts for the snackbar when «Вернуть» could not restore the operation. */
    val messages: Flow<String>

    fun delete(id: OperationId)

    /** «Вернуть». Why it could not be done goes to [messages]. */
    fun undo(id: OperationId)

    /** [undo] for a step of the history: throws `UndoRefused` with the reason. */
    suspend fun takeBack(id: OperationId)

    /** The snackbar went away without «Вернуть». */
    fun settle(id: OperationId)
}
