package app.moneta.feature.reconcile.logic

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.repository.DeletedOperation
import app.moneta.imports.statement.model.Statement

/** The file of the session: nothing yet, being read, read, or not usable. */
internal sealed interface FileState {
    data object Empty : FileState
    data object Loading : FileState
    data class Loaded(val statement: Statement) : FileState
    data class Failed(val error: FileError) : FileState
}

internal enum class FileError { NoTable, Unreadable }

/** The row or operation whose sheet is open. */
internal sealed interface SheetTarget {
    data class Row(val index: Int) : SheetTarget
    data class Operation(val id: OperationId) : SheetTarget
}

/** What the user has chosen on the screens; the decisions «Не учитывать» and «Оставить» live as long as the file. */
internal data class ReconcileSession(
    val accountId: AccountId?,
    val file: FileState = FileState.Empty,
    val page: ReconcilePage = ReconcilePage.Start,
    val tab: ReconcileTab = ReconcileTab.MissingApp,
    val sheet: SheetTarget? = null,
    val ignored: Set<Int> = emptySet(),
    val kept: Set<OperationId> = emptySet(),
    val showAllMatched: Boolean = false,
    /** The wide table shows the matched rows too. */
    val showMatched: Boolean = false,
)

/** What a message of the screen can undo. */
sealed interface UndoAction {
    data class Unignore(val index: Int) : UndoAction
    data class Unkeep(val id: OperationId) : UndoAction
    data class Restore(val deleted: DeletedOperation) : UndoAction
}

/** A snackbar of the screen; [undo] gives the «Вернуть» action. */
data class ReconcileMessage(val text: String, val undo: UndoAction? = null)

/** The parameter of the model in Koin: the account of the route, if it parsed, and whether the screen is wide. */
data class ReconcileArgs(val accountId: AccountId?, val wide: Boolean)
