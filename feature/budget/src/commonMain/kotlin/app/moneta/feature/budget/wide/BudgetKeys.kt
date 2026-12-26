package app.moneta.feature.budget.wide

import androidx.compose.ui.input.key.Key
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.feature.budget.state.BudgetRow
import app.moneta.feature.budget.state.BudgetRowKey

internal sealed interface BudgetKeyAction {
    /** Opens the field of the current row; [typed] replaces its text, empty — the amount as it is. */
    data class Edit(val typed: String) : BudgetKeyAction

    /** No current row: the field of the row the month starts from. */
    data object StartEdit : BudgetKeyAction

    /** The current row is gone: the cursor goes to the row the month starts from, no field opens. */
    data object SelectStart : BudgetKeyAction

    data object ToggleFold : BudgetKeyAction

    data object OpenUncategorized : BudgetKeyAction

    data object PreviousMonth : BudgetKeyAction

    data object NextMonth : BudgetKeyAction

    data object Undo : BudgetKeyAction

    /** Taken and dropped: a digit on a row that takes none would switch the section. */
    data object Swallow : BudgetKeyAction
}

internal const val AMOUNT_STARTS = "0123456789+-\u2212"

/**
 * What a key does outside a field; [typed] — its character, [row] — the current row, [gone] — there is a current row and
 * the table no longer lists it: nothing is typed into another one in its place. `null` — not the table's key.
 */
internal fun budgetKey(shortcut: MtShortcut, typed: Char?, row: BudgetRow?, gone: Boolean = false): BudgetKeyAction? {
    if (shortcut.command) return BudgetKeyAction.Undo.takeIf { shortcut.key == Key.Z && !shortcut.shift }
    if (typed != null && typed in AMOUNT_STARTS) {
        if (row == null) return BudgetKeyAction.Swallow.takeIf { gone }
        return if (row.editable) BudgetKeyAction.Edit(typed.toString()) else BudgetKeyAction.Swallow
    }
    return when (shortcut.key) {
        Key.LeftBracket -> BudgetKeyAction.PreviousMonth
        Key.RightBracket -> BudgetKeyAction.NextMonth
        Key.Enter, Key.F2 -> when {
            gone -> BudgetKeyAction.SelectStart
            row == null -> BudgetKeyAction.StartEdit
            row.editable -> BudgetKeyAction.Edit("")
            row.collapsed != null -> BudgetKeyAction.ToggleFold
            row.key == BudgetRowKey.Uncategorized -> BudgetKeyAction.OpenUncategorized
            else -> null
        }
        Key.DirectionLeft -> BudgetKeyAction.ToggleFold.takeIf { row?.collapsed == false }
        Key.DirectionRight -> BudgetKeyAction.ToggleFold.takeIf { row?.collapsed == true }
        else -> null
    }
}
