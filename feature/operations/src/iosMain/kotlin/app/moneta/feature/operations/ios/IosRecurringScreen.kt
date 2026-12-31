package app.moneta.feature.operations.ios

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.content.MoneyRowContent
import app.moneta.core.designsystem.content.MtEmpty
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.content.RowAvatar
import app.moneta.core.designsystem.ios.CapsuleButton
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.IosSkeleton
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.PressableRow
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.ios.wholeOrdinals
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.feature.operations.recurring.NEW_RULE_TITLE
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

    data class Header(override val key: String, val title: String, val end: String? = null) : RuleItem {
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
        val ready = state as? RecurringListState.Ready
        if (ready == null) {
            IosSkeleton(link, SkeletonKind.Rows)
        } else {
            val rows = ruleItems(ready.list)
            LinkedList(link, rows) {
                items(rows, key = { it.key }, contentType = { it::class }) { item ->
                    when (item) {
                        is RuleItem.Row -> RuleRow(item) { open(IosRuleTarget.Edit(item.rule.id.value.toString())) }
                        is RuleItem.Header -> GroupHeader(item.title, item.end)
                        RuleItem.Empty -> NoRules { open(IosRuleTarget.New(loanAccountId = null)) }
                    }
                }
            }
        }
    }
}

private fun ruleItems(list: RecurringListUi): List<RuleItem> = buildList {
    if (list.active.isNotEmpty()) add(RuleItem.Header("active", "Активные · ${list.active.size}", "следующая"))
    list.active.forEachIndexed { index, rule -> add(RuleItem.Row(rule, RowPlace.of(index, list.active.size), finished = false)) }
    if (list.finished.isNotEmpty()) add(RuleItem.Header("finished", "Завершённые · ${list.finished.size}"))
    list.finished.forEachIndexed { index, rule -> add(RuleItem.Row(rule, RowPlace.of(index, list.finished.size), finished = true)) }
    if (list.isEmpty) add(RuleItem.Empty)
}

@Composable
private fun RuleRow(item: RuleItem.Row, onClick: () -> Unit) {
    val colors = IosTheme.colors
    val rule = item.rule
    val amount = amountText(rule.amount, rule.amountKind)
    val next = rule.next.replace(dayAndMonth, "\u00A0")
    val title = rule.title
    GroupCell(item.place, separatorInset = IosMetrics.TextInset) {
        PressableRow(onClick, Modifier.spokenRow(listOf(title, spokenAmount(amount), rule.subtitle, next).filter { it.isNotEmpty() }.joinToString(", "), onClick = onClick)) {
            MoneyRowContent(
                title = title,
                amount = amount,
                stacked = IosTheme.type.large,
                modifier = Modifier.weight(1f),
                avatar = if (IosTheme.type.huge) null else ({ RowAvatar(rule.avatar) }),
                subtitle = { IosText(wholeOrdinals(rule.subtitle), MonetaTheme.roles.sub, colors.secondary, maxLines = if (IosTheme.type.large) Int.MAX_VALUE else 2) },
                titleColor = if (item.finished) colors.secondary else colors.label,
                amountColor = if (item.finished) colors.secondary else if (rule.amountKind.isIncome) colors.income else colors.label,
                second = next.takeIf { it.isNotEmpty() && !item.finished },
                secondColor = if (rule.overdue) colors.planned else colors.secondary,
            )
            MtIcon("chevron_right", size = 20.dp, tint = colors.tertiary)
        }
    }
}

@Composable
private fun NoRules(onNew: () -> Unit) = MtEmpty(MtIcons.PLANNED, "Регулярных пока нет") {
    CapsuleButton(NEW_RULE_TITLE, onNew)
}
