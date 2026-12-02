package app.moneta.feature.budget.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.BreakdownAlert
import app.moneta.core.designsystem.component.BreakdownSheet
import app.moneta.core.designsystem.component.PlannedOperationRow
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.ExpectedVerdict

/** «Что и когда»: the incomes expected up to the end of the month, with what the free money becomes. */
@Composable
internal fun ExpectedSheet(state: BudgetUiState.Ready, onOpenOperation: (OperationId) -> Unit) {
    val expected = state.expected ?: return
    val free = state.free ?: return
    val colors = MonetaTheme.colors
    BreakdownSheet(Modifier.verticalScroll(rememberScrollState())) {
        Text(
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
                subtitle = row.subtitle,
                icon = row.icon,
                badge = RuDates.shortDate(row.date),
                amount = row.amount,
                onClick = { onOpenOperation(row.operationId) },
                onSkip = null,
                onPost = null,
                amountKind = AmountKind.Income,
            )
        }
        ExpectedSum("Ожидается", expected.total)
        FreeAfterLine(free.total, expected.freeAfter)
        val verdict = expected.verdict
        if (verdict is ExpectedVerdict.Short) {
            BreakdownAlert(expectedShortAlert(verdict.left), Modifier.padding(top = Spacing.space3))
        }
    }
}
