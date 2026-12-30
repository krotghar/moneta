package app.moneta.feature.operations.ios

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.ios.CapsuleButton
import app.moneta.core.designsystem.ios.EmptyNote
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.PressableRow
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.ios.wholeOrdinals
import app.moneta.feature.operations.recurring.RecurringListState
import app.moneta.feature.operations.recurring.RecurringListViewModel
import app.moneta.feature.operations.recurring.logic.RecurringListUi
import app.moneta.feature.operations.recurring.logic.RecurringRowUi
import org.koin.core.Koin
import platform.UIKit.UIViewController

private sealed interface RuleItem : LinkedItem {
    data class Row(val rule: RecurringRowUi, val place: RowPlace, val finished: Boolean) : RuleItem {
        override val key = rule.id.value.toString()
        override val height = 58f
    }

    data object Finished : RuleItem {
        override val key = "finished"
        override val height = 51f
    }

    data object Empty : RuleItem {
        override val key = "empty"
        override val height = 440f
    }
}

/** The recurring rules: those in force by the nearest payment, then the finished ones. */
class IosRecurringScreen(koin: Koin, private val open: (IosRuleTarget) -> Unit) : IosScreen() {
    private val model: RecurringListViewModel = keep("recurring", koin.get())

    override val controller: UIViewController = content {
        val state by model.state.collectAsState()
        (state as? RecurringListState.Ready)?.let { ready ->
            val rows = ruleItems(ready.list)
            LinkedList(link, rows) {
                items(rows, key = { it.key }, contentType = { it::class }) { item ->
                    when (item) {
                        is RuleItem.Row -> RuleRow(item) { open(IosRuleTarget.Edit(item.rule.id.value.toString())) }
                        RuleItem.Finished -> GroupHeader("Завершённые", null)
                        RuleItem.Empty -> NoRules { open(IosRuleTarget.New(loanAccountId = null)) }
                    }
                }
            }
        }
    }
}

private fun ruleItems(list: RecurringListUi): List<RuleItem> = buildList {
    list.active.forEachIndexed { index, rule -> add(RuleItem.Row(rule, RowPlace.of(index, list.active.size), finished = false)) }
    if (list.finished.isNotEmpty()) add(RuleItem.Finished)
    list.finished.forEachIndexed { index, rule -> add(RuleItem.Row(rule, RowPlace.of(index, list.finished.size), finished = true)) }
    if (list.isEmpty) add(RuleItem.Empty)
}

@Composable
private fun RuleRow(item: RuleItem.Row, onClick: () -> Unit) {
    val colors = IosTheme.colors
    val rule = item.rule
    val amount = amountText(rule.amount, rule.amountKind)
    val next = rule.next.replace(dayAndMonth, "\u00A0")
    GroupCell(item.place, separatorInset = IosMetrics.TextInset) {
        PressableRow(onClick, Modifier.spokenRow(listOf(shortTitle(rule.title), spokenAmount(amount), rule.subtitle, next).filter { it.isNotEmpty() }.joinToString(", "), onClick = onClick)) {
            Sign(rule.avatar)
            Amounts(
                Modifier.weight(1f),
                shortTitle(rule.title),
                wholeOrdinals(rule.subtitle),
                amount,
                titleColor = if (item.finished) colors.secondary else colors.label,
                amountColor = if (item.finished) colors.secondary else if (rule.amountKind.isIncome) colors.income else colors.label,
                second = next.takeIf { it.isNotEmpty() && !item.finished },
                secondColor = if (rule.overdue) colors.red else colors.secondary,
                subtitleLines = 2,
            )
        }
    }
}

@Composable
private fun NoRules(onNew: () -> Unit) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    EmptyNote("event_repeat", "Регулярных пока нет")
    CapsuleButton("Новое правило", onNew, Modifier.padding(horizontal = 32.dp))
}
