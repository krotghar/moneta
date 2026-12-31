package app.moneta.feature.operations.ios

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.content.MtEmpty
import app.moneta.core.designsystem.content.OperationRowContent
import app.moneta.core.designsystem.content.OperationRowUi
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.IosSkeleton
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.PressableRow
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.feature.operations.uncategorized.TODO_BADGE
import app.moneta.feature.operations.uncategorized.UncategorizedRow
import app.moneta.feature.operations.uncategorized.UncategorizedUiState
import app.moneta.feature.operations.uncategorized.UncategorizedViewModel
import org.koin.core.Koin
import platform.UIKit.UIViewController

/** What the list asks of the native shell; the ids are text. */
interface IosUncategorizedNavigator {
    /** The sheet of the categories for this operation. */
    fun chooseCategory(operationId: String)

    fun openOperation(operationId: String)

    /** How many are left, for the title. */
    fun showCount(count: Int)
}

private sealed interface SortItem : LinkedItem {
    data class Header(override val key: String, val title: String, val total: String?) : SortItem {
        override val height = 51f
    }

    data class Row(val row: UncategorizedRow, val place: RowPlace) : SortItem {
        override val key = row.operationId.value.toString()
        override val height = 58f
    }

    data object Empty : SortItem {
        override val key = "empty"
        override val height = 380f
    }
}

/** The spending without a category, the newest first: a touch chooses the category, the menu of a held row opens the operation. */
class IosUncategorizedScreen(koin: Koin, private val navigator: IosUncategorizedNavigator) : IosScreen() {
    private val model: UncategorizedViewModel = keep("uncategorized", koin.get())

    override val controller: UIViewController = content {
        val state by model.state.collectAsState()
        LaunchedEffect(state.count) { navigator.showCount(state.count) }
        if (!state.loaded) {
            IosSkeleton(link, SkeletonKind.Rows)
        } else {
            val items = sortItems(state)
            LinkedList(link, items, menu = { (it as? SortItem.Row)?.menu().orEmpty() }) {
                items(items, key = { it.key }, contentType = { it::class }) { item ->
                    when (item) {
                        is SortItem.Header -> GroupHeader(item.title, item.total, item.total?.let(::spokenAmount))
                        is SortItem.Row -> SortRow(item)
                        SortItem.Empty -> MtEmpty("check_circle", "Всё разобрано", Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }

    private fun SortItem.Row.menu(): List<RowAction> = listOf(RowAction("Открыть операцию", "edit") { navigator.openOperation(key) })

    @Composable
    private fun SortRow(item: SortItem.Row) {
        val row = item.row
        val choose = { navigator.chooseCategory(item.key) }
        val spoken = listOf(row.title, spokenAmount(amountText(row.amount, AmountKind.Expense)), TODO_BADGE, row.subtitle)
            .filter { it.isNotEmpty() }.joinToString(", ")
        GroupCell(item.place, separatorInset = IosMetrics.TextInset) {
            PressableRow(choose, Modifier.spokenRow(spoken, item.menu(), choose)) {
                OperationRowContent(
                    OperationRowUi(
                        title = row.title,
                        subtitle = row.subtitle,
                        avatar = OperationAvatar.Category(MtIcons.UNCATEGORIZED, CategoryColor.Graphite),
                        amount = row.amount,
                        amountKind = AmountKind.Expense,
                        todo = TODO_BADGE,
                    ),
                    IosTheme.type.large,
                    Modifier.weight(1f),
                    showAvatar = !IosTheme.type.huge,
                )
            }
        }
    }
}

private fun sortItems(state: UncategorizedUiState): List<SortItem> = buildList {
    state.days.forEach { day ->
        add(SortItem.Header("day-${day.title}", day.title, day.total))
        day.rows.forEachIndexed { index, row -> add(SortItem.Row(row, RowPlace.of(index, day.rows.size))) }
    }
    if (state.days.isEmpty()) add(SortItem.Empty)
}
