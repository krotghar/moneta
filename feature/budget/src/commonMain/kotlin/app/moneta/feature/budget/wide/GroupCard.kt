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
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.CardPart
import app.moneta.feature.budget.state.EnvelopeGroupUi
import app.moneta.feature.budget.state.PartKind
import app.moneta.feature.budget.state.envelopeParts
import app.moneta.feature.budget.ui.BudgetSheet
import app.moneta.feature.budget.state.groupMembers
import app.moneta.feature.budget.state.isHiddenArchived
import app.moneta.feature.budget.ui.groupWarning
import app.moneta.feature.budget.ui.minusOf
import kotlinx.datetime.YearMonth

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
                    if (own != null) CardLine("Свои деньги", AllocateEditor.plain(own.available!!.total), color = red(own.available.total))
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
            val available = own.available?.total
            item { CardTitle("Свои деньги группы") }
            item {
                CardBox {
                    envelopeParts(own).forEach { part ->
                        PartLine(part, state.month, carryCaption(state, own).takeIf { part.kind == PartKind.Carry })
                    }
                    if (available != null) {
                        Divider()
                        CardLine("Свои деньги", AllocateEditor.plain(available), color = red(available), total = true)
                    }
                }
            }
            item { CardNote("Ими покрывается перерасход подкатегорий") }
            val poolMinus = minusOf(own, state.mainCurrency)
            if (state.canEdit && (group.uncoveredTotal + poolMinus).amountMinor > 0) {
                item { CardWarning(groupWarning(state, group, poolMinus)) }
            }
            item {
                Column {
                    if (state.canEdit && !own.isHiddenArchived()) AmountBlock(state, own, actions.write)
                    EnvelopeActions(state, own, currentMonth, actions, take)
                }
            }
        }
        plannedOperations(state, members.all, actions)
        operations()
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(Modifier.fillMaxWidth().padding(vertical = 3.dp), color = MonetaTheme.colors.outlineVariant)
}

@Composable
private fun red(amount: Money): Color = if (amount.amountMinor < 0) MonetaTheme.extendedColors.budgetOver else Color.Unspecified
