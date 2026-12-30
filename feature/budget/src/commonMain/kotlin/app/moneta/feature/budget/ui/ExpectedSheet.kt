package app.moneta.feature.budget.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.BreakdownSheet
import app.moneta.core.designsystem.component.PlannedOperationRow
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import app.moneta.feature.budget.state.BudgetUiState

/** «Что и когда»: the incomes expected up to the end of the month; reference only, they cover nothing before they come. */
@Composable
internal fun ExpectedSheet(
    state: BudgetUiState.Ready,
    onOpenOperation: (OperationId) -> Unit,
    onPostRecurring: (RecurringOperationId, LocalDate) -> Unit = { _, _ -> },
    showTitle: Boolean = true,
) {
    val expected = state.expected ?: return
    if (state.free == null) return
    val colors = MonetaTheme.colors
    val content: @Composable ColumnScope.() -> Unit = {
        if (showTitle) Text(
            expectedSheetTitle(state.month),
            style = MonetaTheme.typography.titleMedium,
            color = colors.onSurface,
            modifier = Modifier.padding(horizontal = Spacing.space4),
        )
        Text(
            "Запланированные доходы на бюджетные счета. В «Свободные» попадут в день поступления — до того только справочно.",
            style = MonetaTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space1, bottom = Spacing.space2),
        )
        expected.rows.forEach { row ->
            PlannedOperationRow(
                title = row.title,
                subtitle = expectedRowSubtitle(row),
                icon = row.icon,
                badge = if (row.overdue) OVERDUE_BADGE else RuDates.dayMonthShort(row.date),
                amount = row.amount,
                onClick = {
                    val recurringId = row.recurringId
                    val operationId = row.operationId
                    if (recurringId != null) {
                        onPostRecurring(recurringId, row.date)
                    } else if (operationId != null) {
                        onOpenOperation(operationId)
                    }
                },
                onSkip = null,
                onPost = null,
                amountKind = AmountKind.Income,
            )
        }
        ExpectedSum("Ожидается", expected.total)
    }
    val scroll = Modifier.verticalScroll(rememberScrollState())
    // The card has its header above: the room a sheet keeps at its top would be a gap there.
    if (showTitle) BreakdownSheet(scroll, content) else Column(scroll.fillMaxWidth().padding(bottom = Spacing.space4), content = content)
}
