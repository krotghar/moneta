package app.moneta.feature.operations.ios

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.sfSymbolOf
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.repository.OperationRepository
import app.moneta.feature.operations.picker.CategoryAllState
import app.moneta.feature.operations.picker.CategoryAllViewModel
import app.moneta.feature.operations.picker.CategoryPickMode
import app.moneta.feature.operations.picker.logic.CategoryNode
import app.moneta.feature.operations.table.OperationEdits
import app.moneta.feature.operations.table.logic.FieldEdit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.yearMonth
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import platform.UIKit.UIViewController

/** The groups with their envelopes; [left] — what is left in an envelope, by the text of its id. */
internal fun CategoryAllState.items(left: Map<String, Money>, selected: CategoryId?, onPick: (CategoryId) -> Unit): List<PickItem> =
    (nodes + refundNodes).flatMap { node ->
        val members = if (node.children.isEmpty()) listOf(node.parent) else node.children + node.parent
        listOf(PickItem.Header("group-${node.parent.id.value}", node.parent.name)) + members.mapIndexed { index, category ->
            node.row(category, RowPlace.of(index, members.size), left[category.id.value.toString()], category.id == selected) { onPick(category.id) }
        }
    }

private fun CategoryNode.row(category: Category, place: RowPlace, left: Money?, checked: Boolean, onPick: () -> Unit): PickItem {
    val visual = visuals.getValue(category.id)
    return PickItem.Row(
        key = category.id.value.toString(),
        title = category.name,
        place = place,
        symbol = sfSymbolOf(visual.icon),
        color = visual.color,
        value = left?.let { formatAmount(it, AmountSign.Auto) }.orEmpty(),
        negative = left != null && left.amountMinor < 0,
        checked = checked,
        onPick = onPick,
    )
}

/** The category of one written operation, chosen from the list without opening its form. */
class IosCategoryPickScreen(koin: Koin, operationId: String, onPicked: () -> Unit) : IosScreen() {
    private val all: CategoryAllViewModel = keep("categories", koin.get { parametersOf(CategoryPickMode.Expense) })
    private val rows = combine(all.state, envelopesLeft(koin, operationId(operationId))) { list, left ->
        if (list.isLoading) return@combine null
        list.items(left, selected = null) { id ->
            koin.get<OperationEdits>().apply(operationId(operationId), FieldEdit.SetCategory(id), onWritten = Haptics::success)
            onPicked()
        }
    }

    fun search(text: String) = all.setQuery(text)

    override val controller: UIViewController = content(sheet = true) {
        val items by remember { rows }.collectAsState(null)
        items?.let { PickList(link, it, "Ничего не найдено") }
    }
}

/** What is left in every envelope in the month of [operation] or in this one, by the text of its id; empty while the budget is counted. */
internal fun envelopesLeft(koin: Koin, operation: OperationId? = null): Flow<Map<String, Money>> = flow {
    emit(emptyMap())
    val written = operation?.let { koin.get<OperationRepository>().observeOperation(it).first() }?.date
    val day = written ?: koin.get<TodaySource>().observeToday().first()
    emitAll(koin.get<BudgetService>().observeMonth(day.yearMonth).map(::envelopesLeft).catch { emit(emptyMap()) })
}

private fun envelopesLeft(budget: BudgetSnapshot): Map<String, Money> =
    ((budget as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active)?.envelopes
        ?.associate { it.categoryId.value.toString() to it.available.total }.orEmpty()
