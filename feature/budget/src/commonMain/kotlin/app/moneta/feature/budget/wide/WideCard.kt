package app.moneta.feature.budget.wide

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.ui.BudgetSheet
import app.moneta.feature.budget.ui.ExpectedSheet
import app.moneta.feature.budget.ui.OverspentSheet
import app.moneta.feature.budget.ui.minusOf
import kotlinx.datetime.YearMonth

/** The card of a wide window; the phone has sheets of its own. */
@Composable
internal fun WideCard(
    item: BudgetSheet,
    state: BudgetUiState.Ready,
    currentMonth: YearMonth,
    actions: CardActions,
    onClose: () -> Unit,
    take: TakeRequest,
) {
    when (item) {
        BudgetSheet.Free -> FreeCard(state, onClose)
        BudgetSheet.Expected -> Column(Modifier.fillMaxSize()) {
            MtCardHeader("Ожидается", onClose, subtitle = "до конца ${RuDates.genitive(state.month)}")
            ExpectedSheet(state, actions.openOperation, actions.postRecurring, showTitle = false)
        }
        BudgetSheet.Overspent -> Column(Modifier.fillMaxSize()) {
            val total = state.overspent.map { minusOf(it, state.mainCurrency) }.sum(state.mainCurrency)
            MtCardHeader("Перерасход · ${formatAmount(total, AmountSign.None)}", onClose)
            OverspentSheet(
                state,
                onOpen = { actions.show(BudgetSheet.Envelope(it)) },
                onCoverAll = actions.coverAll,
                showTitle = false,
            )
        }
        is BudgetSheet.Envelope -> {
            val group = state.groups.firstOrNull { it.categoryId == item.categoryId && it.hasSubcategories }
            val envelope = state.envelopes.firstOrNull { it.categoryId == item.categoryId }
            when {
                group != null -> GroupCard(state, group, currentMonth, actions, onClose, take)
                envelope != null -> EnvelopeCard(state, envelope, currentMonth, actions, onClose, take)
                else -> NoEnvelopeCard(state.names.categories[item.categoryId].orEmpty(), onClose)
            }
        }
    }
}
