package app.moneta.feature.budget.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.freeDetails

/** «Из чего „Свободно“»: what came in, what was taken and what is set aside for later. */
@Composable
internal fun FreeSheet(state: BudgetUiState.Ready, list: LazyListState, onOpenOperation: (OperationId) -> Unit) {
    val details = remember(state) { freeDetails(state) } ?: return
    val stacked = LocalDensity.current.fontScale >= 1.5f
    SheetList(inSheet = true, list) {
        item { SheetHead(FREE_TITLE) }
        item {
            val total = details.sum.total.amount
            SheetHero(total, if (total.amountMinor < 0) MonetaTheme.extendedColors.budgetOver else MonetaTheme.colors.onSurface)
        }
        item { LinesCard(details.sum) }
        details.sections.forEach { section ->
            item { ListHeader(title = section.title, trailing = formatAmount(section.total, AmountSign.Explicit), stacked = stacked) }
            items(section.rows) { MoneyLine(it, onOpenOperation) }
        }
        item { Spacer(Modifier.height(Spacing.space2)) }
    }
}
