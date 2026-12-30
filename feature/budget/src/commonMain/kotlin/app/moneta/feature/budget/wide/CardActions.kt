package app.moneta.feature.budget.wide

import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.budget.state.AllocationInput
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.MoveEndUi
import app.moneta.feature.budget.ui.BudgetSheet
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

/** What a card can do; everything that touches money goes through the table's model, one step of «Вернуть» each. */
internal class CardActions(
    val write: (EnvelopeUi, AllocationInput) -> Unit,
    /** What was typed for [month], which may have left the screen since. */
    val writeTyped: (EnvelopeUi, month: YearMonth, AllocationInput) -> Unit,
    /** A text gone with its field that is no amount. */
    val notWritten: (EnvelopeUi, String) -> Unit,
    val focusTable: () -> Unit,
    /** The press of Esc dropped a text of the card: its release must not close the card. */
    val escaped: () -> Unit,
    val move: (from: MoveEndUi, to: MoveEndUi, amount: Money) -> Unit,
    val release: (EnvelopeUi) -> Unit,
    val coverAll: () -> Unit,
    val show: (BudgetSheet) -> Unit,
    val openOperation: (OperationId) -> Unit,
    /** The operations of the category in the month of the screen, in the table. */
    val openTable: (CategoryId) -> Unit,
    val postRecurring: (RecurringOperationId, LocalDate) -> Unit,
)
