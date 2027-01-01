package app.moneta.feature.budget.wide

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.freeDetails
import app.moneta.feature.budget.ui.FREE_TITLE
import app.moneta.feature.budget.ui.LinesCard
import app.moneta.feature.budget.ui.MoneyLine

/** What «Свободно» is made of. [onClose] is `null` where the card is shown because nothing is chosen. */
@Composable
internal fun FreeCard(state: BudgetUiState.Ready, onClose: (() -> Unit)?, onOpenOperation: (OperationId) -> Unit) {
    val details = remember(state) { freeDetails(state) } ?: return
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            if (onClose != null) {
                MtCardHeader(FREE_TITLE, onClose)
            } else {
                Text(
                    FREE_TITLE,
                    Modifier.padding(start = CardSide, end = CardSide, top = 16.dp, bottom = 8.dp),
                    style = MonetaTheme.roles.head,
                    color = MonetaTheme.colors.onSurface,
                )
            }
        }
        item {
            val total = details.sum.total.amount
            CardAmount(total, if (total.amountMinor < 0) MonetaTheme.extendedColors.budgetOver else MonetaTheme.colors.onSurface)
        }
        item { LinesCard(details.sum, MonetaTheme.colors.surface, MtShapes.md) }
        details.sections.forEach { section ->
            item { ListHeader(title = section.title, trailing = formatAmount(section.total, AmountSign.Explicit)) }
            items(section.rows) { MoneyLine(it, onOpenOperation) }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}
