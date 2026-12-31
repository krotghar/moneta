package app.moneta.feature.operations.feed

import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.accountIds
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth

/** Filters of the feed, all optional; without a month the feed is all time, newest first. [query] — the search ([FeedSearch]). */
internal data class FeedFilter(
    val month: YearMonth? = null,
    val accountId: AccountId? = null,
    val categoryId: CategoryId? = null,
    val tagId: TagId? = null,
    val query: String = "",
) {
    /** A chip filter is chosen: «Сбросить» is offered. */
    val hasChips: Boolean get() = month != null || accountId != null || categoryId != null || tagId != null

    /** Something narrows the feed: the total line is shown. */
    val isActive: Boolean get() = hasChips || query.isNotBlank()

    /**
     * The part of the filter the repository can apply. The category is not in it: the repository matches it
     * exactly, while the feed also shows the subcategories of the chosen one ([accepts]).
     */
    fun toOperationFilter(): OperationFilter = OperationFilter(
        accountId = accountId,
        tagId = tagId,
        from = month?.firstDay,
        to = month?.lastDay,
    )

    /** The chosen category and its subcategories; `null` when the category is not filtered. */
    fun categoryIds(categories: List<Category>): Set<CategoryId>? {
        val chosen = categoryId ?: return null
        return setOf(chosen) + categories.filter { it.parentId == chosen }.map { it.id }
    }

    fun accepts(operation: Operation, categoryIds: Set<CategoryId>?): Boolean =
        categoryIds == null || operation.categoryId() in categoryIds

    /**
     * An awaited occurrence of a recurring rule passes the same filters as an operation: the month by its date (a past month has no awaited rows),
     * the account by any account of the rule, the category with its subcategories. Rules have no tags, so a tag
     * filter hides them.
     */
    fun accepts(occurrence: PlannedOccurrence, categoryIds: Set<CategoryId>?, today: LocalDate): Boolean {
        val details = occurrence.rule.details
        return tagId == null &&
            (month == null || (month >= YearMonth(today.year, today.month) && occurrence.date >= month.firstDay && occurrence.date <= month.lastDay)) &&
            (accountId == null || accountId in details.accountIds()) &&
            (categoryIds == null || details.categoryId() in categoryIds)
    }
}

internal fun Operation.categoryId(): CategoryId? = details.categoryId()

/**
 * The first [limit] of [operations] (newest first) rounded up to whole days, so a day is never cut in two
 * between pages.
 */
internal fun firstDays(operations: List<Operation>, limit: Int): List<Operation> {
    if (operations.size <= limit) return operations
    val lastDate = operations[limit - 1].date
    return operations.takeWhile { it.date >= lastDate }
}

/** [section] — the group heading of the choice list (the year of a month). */
internal data class FilterItem<T : Any>(
    val value: T,
    val label: String,
    val indented: Boolean = false,
    val section: String? = null,
    val visual: CategoryVisual? = null,
)

/** Choices of the four filter menus. «Все …» (reset) is not in the lists: the screen adds it. */
internal data class FeedMenus(
    val months: List<FilterItem<YearMonth>>,
    val accounts: List<FilterItem<AccountId>>,
    val categories: List<FilterItem<CategoryId>>,
    val tags: List<FilterItem<TagId>>,
) {
    companion object {
        /**
         * Months — from the month of the first operation (the current one if there are none) to the current one,
         * newest first. Accounts — not archived plus archived with operations. Categories — top-level ones with
         * their children indented, without the system and archived ones. Tags — not archived.
         */
        fun build(
            earliestOperation: LocalDate?,
            today: LocalDate,
            accounts: List<Account>,
            accountIdsWithOperations: Set<AccountId>,
            categories: List<Category>,
            tags: List<Tag>,
        ): FeedMenus {
            val current = YearMonth(today.year, today.month)
            val first = earliestOperation?.let { YearMonth(it.year, it.month) }?.takeIf { it < current } ?: current
            val months = generateSequence(current) { if (it > first) it.minusMonth() else null }
                .map { FilterItem(it, RuDates.monthName(it, today.year), section = it.year.toString()) }
                .toList()
            val categoryItems = categories
                .filter { !it.isSystem && !it.archived }
                .let { visible ->
                    val roots = visible.filter { it.parentId == null }.sortedBy { it.name.lowercase() }
                    val byId = categories.associateBy { it.id }
                    roots.flatMap { root ->
                        listOf(FilterItem(root.id, root.name, visual = categoryVisualOf(root, byId))) +
                            visible.filter { it.parentId == root.id }
                                .sortedBy { it.name.lowercase() }
                                .map { FilterItem(it.id, it.name, indented = true, visual = categoryVisualOf(it, byId)) }
                    }
                }
            return FeedMenus(
                months = months,
                accounts = accounts
                    .filter { !it.archived || it.id in accountIdsWithOperations }
                    .map { FilterItem(it.id, it.name) },
                categories = categoryItems,
                tags = tags.filter { !it.archived }.sortedBy { it.name.lowercase() }.map { FilterItem(it.id, it.name) },
            )
        }
    }
}

/** The choice list of a filter sheet. */
internal object FilterChoices {
    /** Longer lists get a search field. */
    const val SEARCH_FROM = 8

    /**
     * Items whose label contains [text], case ignored; a matching subcategory brings its parent (the item before the
     * indented run) so it stays readable. Blank [text] — all items.
     */
    fun <T : Any> matching(items: List<FilterItem<T>>, text: String): List<FilterItem<T>> {
        val needle = text.trim().lowercase()
        if (needle.isEmpty()) return items
        val result = mutableListOf<FilterItem<T>>()
        var parent: FilterItem<T>? = null
        items.forEach { item ->
            if (!item.indented) parent = item
            if (!item.label.lowercase().contains(needle)) return@forEach
            val root = parent
            if (item.indented && root != null && result.lastOrNull { !it.indented } !== root) result += root
            result += item
        }
        return result
    }
}
