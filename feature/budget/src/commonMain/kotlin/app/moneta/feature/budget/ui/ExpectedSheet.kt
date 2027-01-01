package app.moneta.feature.budget.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.content.PlannedRowUiContent
import app.moneta.core.designsystem.content.SumLine
import app.moneta.core.designsystem.content.SumLinesContent
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.ExpectedRowUi
import kotlinx.datetime.LocalDate

/** An expected income as a row of money that is not posted yet. */
internal fun expectedRow(row: ExpectedRowUi) = PlannedRowUiContent(
    row.title, row.subtitle, row.icon, dueBadge(row.date, row.overdue), row.overdue, row.amount, AmountKind.PlannedIncome,
)

/** «Что и когда»: the incomes expected up to the end of the month; reference only, they cover nothing before they come. */
@Composable
internal fun ExpectedSheet(
    state: BudgetUiState.Ready,
    onOpenOperation: (OperationId) -> Unit,
    onPostRecurring: (RecurringOperationId, LocalDate) -> Unit = { _, _ -> },
    /** `false` in the card of a wide window, which has a header of its own. */
    showTitle: Boolean = true,
    /** Held by the caller for a sheet: an operation opened from it comes back to its place. */
    list: LazyListState = rememberLazyListState(),
) {
    val expected = state.expected ?: return
    if (state.free == null) return
    SheetList(inSheet = showTitle, list) {
        if (showTitle) item { SheetHead(expectedSheetTitle(state.month)) }
        items(expected.rows) { row ->
            PlannedLine(expectedRow(row)) {
                val recurringId = row.recurringId
                val operationId = row.operationId
                if (recurringId != null) {
                    onPostRecurring(recurringId, row.date)
                } else if (operationId != null) {
                    onOpenOperation(operationId)
                }
            }
        }
        item {
            SumLinesContent(
                emptyList(),
                SumLine("Ожидается", formatAmount(expected.total, AmountSign.Plus), color = MonetaTheme.extendedColors.planned),
                Modifier.padding(horizontal = Spacing.space4),
            )
        }
        item { Spacer(Modifier.height(Spacing.space2)) }
    }
}
