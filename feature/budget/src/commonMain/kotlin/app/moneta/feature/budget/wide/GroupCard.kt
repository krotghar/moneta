package app.moneta.feature.budget.wide

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.CardPart
import app.moneta.feature.budget.state.EnvelopeGroupUi
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.PartKind
import app.moneta.feature.budget.state.envelopeParts
import app.moneta.feature.budget.ui.BudgetSheet
import app.moneta.feature.budget.state.groupMembers
import app.moneta.feature.budget.state.isHiddenArchived
import app.moneta.feature.budget.ui.groupWarning
import app.moneta.feature.budget.ui.minusOf
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth

@Composable
internal fun GroupCard(
    state: BudgetUiState.Ready,
    group: EnvelopeGroupUi,
    currentMonth: YearMonth,
    actions: CardActions,
    onClose: () -> Unit,
    take: TakeRequest,
) {
    val members = groupMembers(state, group)
    val own = members.own
    val operations = operationsBlock(state, members.all) { actions.openTable(group.categoryId) }
    LazyColumn(Modifier.fillMaxSize()) {
        item { MtCardHeader(group.name, onClose) }
        val total = group.available
        if (total != null) {
            item { CardAmount(total) }
            item { CardTitle("Из чего") }
            item {
                CardBox {
                    if (own != null && own.hasOwnMoney()) {
                        val available = own.available!!.total
                        CardLine("Свои деньги", AllocateEditor.plain(available), color = red(available), caption = ownMoneyCaption(state, own))
                    }
                    members.children.forEach { child ->
                        val available = child.available!!.total
                        CardLine(child.name, AllocateEditor.plain(available), color = red(available)) {
                            actions.show(BudgetSheet.Envelope(child.categoryId))
                        }
                    }
                    Divider()
                    CardLine("Доступно в группе", AllocateEditor.plain(total), color = red(total), total = true)
                }
            }
        } else {
            // Before the budget start: what was planned and spent, no «Доступно».
            item {
                CardBox {
                    val parts = members.all.flatMap(::envelopeParts)
                    listOf(PartKind.Allocated, PartKind.Spent, PartKind.Refunds).forEach { kind ->
                        val amounts = parts.filter { it.kind == kind }.map { it.amount }
                        if (amounts.isNotEmpty()) PartLine(CardPart(kind, amounts.sum(state.mainCurrency)), state.month)
                    }
                }
            }
        }
        if (own != null) {
            val poolMinus = minusOf(own, state.mainCurrency)
            if (state.canEdit && (group.uncoveredTotal + poolMinus).amountMinor > 0) {
                item { CardWarning(groupWarning(state, group, poolMinus)) }
            }
            item {
                Column {
                    if (state.canEdit && !own.isHiddenArchived()) AmountBlock(state, own, actions)
                    EnvelopeActions(state, own, currentMonth, actions, take)
                }
            }
        }
        plannedOperations(state, members.all, actions)
        operations()
    }
}

private fun EnvelopeUi.hasOwnMoney(): Boolean = envelopeParts(this).any { !it.amount.isZero }

/** What the own money of a group is made of, in a line; `null` when that would only repeat the amount. */
internal fun ownMoneyCaption(state: BudgetUiState.Ready, own: EnvelopeUi): String? {
    val parts = envelopeParts(own).filter { !it.amount.isZero }
    if (parts.size < 2) return null
    return parts.joinToString(" · ") { part ->
        val label = when (part.kind) {
            PartKind.Carry -> "с ${RuDates.genitive(state.month.minusMonth())}"
            PartKind.Allocated -> "распределено"
            PartKind.Spent -> "потрачено"
            PartKind.Refunds -> "возвраты"
            PartKind.Covered -> "покрыто у подкатегорий"
        }
        // Spending and coverage are told by their words, the rest may be below zero by itself.
        val amount = if (part.kind == PartKind.Spent || part.kind == PartKind.Covered) -part.amount else part.amount
        "$label ${AllocateEditor.plain(amount)}"
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(Modifier.fillMaxWidth().padding(vertical = 3.dp), color = MonetaTheme.colors.outlineVariant)
}

@Composable
private fun red(amount: Money): Color = if (amount.amountMinor < 0) MonetaTheme.extendedColors.budgetOver else Color.Unspecified
