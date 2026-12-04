package app.moneta.feature.categories.logic

import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.categoryId

enum class CategorySegment { Expenses, Incomes, Tags }

data class CategoryChild(val category: Category, val operationCount: Int, val visual: CategoryVisual)

data class CategoryGroup(
    val parent: Category,
    val children: List<CategoryChild>,
    /** Own operations of the parent plus the operations of its subcategories. */
    val operationCount: Int,
    val subtitle: String,
    val visual: CategoryVisual,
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
        val byId = categories.associateBy { it.id }
        val counts = operations.mapNotNull { it.details.categoryId() }.groupingBy { it }.eachCount()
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
                    .map { CategoryChild(it, counts[it.id] ?: 0, categoryVisualOf(it, byId)) }
                val total = (counts[parent.id] ?: 0) + children.sumOf { it.operationCount }
                CategoryGroup(parent, children, total, subtitle(children.size, total), categoryVisualOf(parent, byId))
            }
        val archived = inSegment
            .filter { it.archived }
            .sortedBy { it.name.lowercase() }
            .map { CategoryChild(it, counts[it.id] ?: 0, categoryVisualOf(it, byId)) }
        return CategoriesTreeResult(groups, archived)
    }

    fun operationsText(count: Int): String = "$count ${ruPlural(count, "операция", "операции", "операций")}"

    private fun subtitle(childCount: Int, total: Int): String =
        if (childCount == 0) {
            operationsText(total)
        } else {
            "$childCount ${ruPlural(childCount, "подкатегория", "подкатегории", "подкатегорий")} · ${operationsText(total)}"
        }
}
