package app.moneytracker.feature.categories.logic

import app.moneytracker.core.designsystem.format.ruPlural
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails

enum class CategorySegment { Expenses, Incomes, Tags }

data class CategoryChild(val category: Category, val operationCount: Int)

data class CategoryGroup(
    val parent: Category,
    val children: List<CategoryChild>,
    /** Own operations of the parent plus the operations of its subcategories. */
    val operationCount: Int,
    val subtitle: String,
)

data class CategoriesTreeResult(
    val groups: List<CategoryGroup>,
    val archived: List<CategoryChild>,
)

object CategoriesTree {

    fun build(categories: List<Category>, operations: List<Operation>, segment: CategorySegment): CategoriesTreeResult {
        if (segment == CategorySegment.Tags) return CategoriesTreeResult(emptyList(), emptyList())
        val kinds = if (segment == CategorySegment.Expenses) {
            setOf(CategoryKind.EXPENSE, CategoryKind.BOTH)
        } else {
            setOf(CategoryKind.INCOME, CategoryKind.BOTH)
        }
        val counts = operations.mapNotNull { categoryIdOf(it.details) }.groupingBy { it }.eachCount()
        val inSegment = categories.filter { !it.isSystem && it.kind in kinds }
        val active = inSegment.filter { !it.archived }
        val activeIds = active.map { it.id }.toSet()
        val childrenByParent = active.filter { it.parentId in activeIds }.groupBy { it.parentId }
        val groups = active
            .filter { it.parentId == null || it.parentId !in activeIds }
            .sortedBy { it.name.lowercase() }
            .map { parent ->
                val children = childrenByParent[parent.id].orEmpty()
                    .sortedBy { it.name.lowercase() }
                    .map { CategoryChild(it, counts[it.id] ?: 0) }
                val total = (counts[parent.id] ?: 0) + children.sumOf { it.operationCount }
                CategoryGroup(parent, children, total, subtitle(children.size, total))
            }
        val archived = inSegment
            .filter { it.archived }
            .sortedBy { it.name.lowercase() }
            .map { CategoryChild(it, counts[it.id] ?: 0) }
        return CategoriesTreeResult(groups, archived)
    }

    fun operationsText(count: Int): String = "$count ${ruPlural(count, "операция", "операции", "операций")}"

    private fun subtitle(childCount: Int, total: Int): String =
        if (childCount == 0) {
            operationsText(total)
        } else {
            "$childCount ${ruPlural(childCount, "подкатегория", "подкатегории", "подкатегорий")} · ${operationsText(total)}"
        }

    private fun categoryIdOf(details: OperationDetails): CategoryId? = when (details) {
        is OperationDetails.Expense -> details.categoryId
        is OperationDetails.Income -> details.categoryId
        is OperationDetails.Transfer -> details.categoryId
        is OperationDetails.Debt -> null
    }
}
