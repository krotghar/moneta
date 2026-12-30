package app.moneta.feature.categories.logic

import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.text.countLabel
import app.moneta.core.model.budget.BudgetAllocation
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.tag.Tag
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth

/** A row of the table of categories and tags. */
sealed interface DirectoryRow {
    val key: String

    /** A heading or a top-level category. */
    val isGroup: Boolean

    /** «Доходы», «Метки», «Архив · N»; only the archive opens, the others have no [open]. */
    data class Header(override val key: String, val title: String, val open: Boolean? = null) : DirectoryRow {
        override val isGroup get() = true
    }

    data class CategoryItem(
        val category: Category,
        val visual: CategoryVisual,
        val isSubcategory: Boolean,
        /** With the operations of the subcategories for their parent. */
        val operationCount: Int,
        val lastDate: LocalDate?,
        /** Allocated in the current month; `null` for incomes, groups, the archive and when there is nothing. */
        val allocated: Money?,
        override val isGroup: Boolean,
    ) : DirectoryRow {
        override val key get() = "c:${category.id.value}"
        val kindText: String
            get() = when (category.kind) {
                CategoryKind.EXPENSE -> "Расход"
                CategoryKind.INCOME -> "Доход"
                CategoryKind.BOTH -> "Оба"
            }
    }

    data class TagItem(val tag: Tag, val operationCount: Int, val lastDate: LocalDate?) : DirectoryRow {
        override val key get() = "t:${tag.id.value}"
        override val isGroup get() = false
        val kindText: String get() = "Метка"
    }
}

object DirectoryRows {
    const val INCOMES_KEY = "h:incomes"
    const val TAGS_KEY = "h:tags"
    const val ARCHIVE_KEY = "h:archive"

    /**
     * Expenses (with the categories of both kinds), incomes, tags and the archived categories under [archiveOpen].
     * A subcategory follows its parent whatever its kind; with an archived parent it is a top-level one.
     * Planned operations, dated after [today], do not move the «last» date.
     */
    fun build(
        categories: List<Category>,
        operations: List<Operation>,
        tags: List<Tag>,
        allocations: List<BudgetAllocation>,
        today: LocalDate,
        archiveOpen: Boolean,
    ): List<DirectoryRow> {
        val byId = categories.associateBy { it.id }
        val used = operations.groupBy { it.details.categoryId() }
        val month = today.yearMonth
        val allocated = allocations.filter { it.month == month && !it.amount.isZero }.associate { it.categoryId to it.amount }
        fun List<Operation>.lastDate() = filter { it.date <= today }.maxOfOrNull { it.date }

        fun item(category: Category, isSubcategory: Boolean, children: List<Category> = emptyList()): DirectoryRow.CategoryItem {
            val own = used[category.id].orEmpty() + children.flatMap { used[it.id].orEmpty() }
            val budgeted = !category.archived && category.kind != CategoryKind.INCOME && children.isEmpty()
            return DirectoryRow.CategoryItem(
                category = category,
                visual = categoryVisualOf(category, byId),
                isSubcategory = isSubcategory,
                operationCount = own.size,
                lastDate = own.lastDate(),
                allocated = if (budgeted) allocated[category.id] else null,
                isGroup = !isSubcategory && !category.archived,
            )
        }

        val (archived, active) = categories.filter { !it.isSystem }.sortedBy { it.name.lowercase() }.partition { it.archived }
        val activeIds = active.map { it.id }.toSet()
        val childrenByParent = active.filter { it.parentId in activeIds }.groupBy { it.parentId }
        val (incomes, expenses) = active.filter { it.parentId !in activeIds }.partition { it.kind == CategoryKind.INCOME }
        fun branch(parent: Category): List<DirectoryRow> {
            val children = childrenByParent[parent.id].orEmpty()
            return listOf(item(parent, isSubcategory = false, children)) + children.map { item(it, isSubcategory = true) }
        }

        return buildList {
            expenses.forEach { addAll(branch(it)) }
            if (incomes.isNotEmpty()) {
                add(DirectoryRow.Header(INCOMES_KEY, "Доходы"))
                incomes.forEach { addAll(branch(it)) }
            }
            if (tags.isNotEmpty()) {
                add(DirectoryRow.Header(TAGS_KEY, "Метки"))
                val tagged = operations.flatMap { operation -> operation.tagIds.map { it to operation } }
                    .groupBy({ it.first }, { it.second })
                tags.sortedBy { it.name.lowercase() }.forEach { tag ->
                    val own = tagged[tag.id].orEmpty()
                    add(DirectoryRow.TagItem(tag, own.size, own.lastDate()))
                }
            }
            if (archived.isNotEmpty()) {
                add(DirectoryRow.Header(ARCHIVE_KEY, countLabel(Words.ARCHIVE, archived.size), open = archiveOpen))
                if (archiveOpen) archived.forEach { add(item(it, isSubcategory = false)) }
            }
        }
    }
}
