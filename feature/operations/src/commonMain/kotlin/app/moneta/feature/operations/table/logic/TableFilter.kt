package app.moneta.feature.operations.table.logic

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.operation.accountIds
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.tag.TagId
import app.moneta.feature.operations.feed.FeedFilter
import app.moneta.feature.operations.feed.FeedSearch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth

internal enum class TableView { All, Uncategorized, Awaiting }

/** What the table shows. [month] `null` — all time; a search and the views other than [TableView.All] look through all time too. */
internal data class TableFilter(
    val month: YearMonth?,
    val view: TableView = TableView.All,
    val accountId: AccountId? = null,
    val categoryId: CategoryId? = null,
    val kind: OperationKind? = null,
    val tagId: TagId? = null,
    val query: String = "",
) {
    val allTime: Boolean get() = month == null || query.isNotBlank() || view != TableView.All

    /** The arrows of the month work: nothing but the month itself makes the table show all time. */
    val canStep: Boolean get() = query.isBlank() && view == TableView.All

    /** `‹ ›`: [delta] months on inside [months]; from «Всё время» — back to [last], the month shown before. */
    fun step(delta: Int, last: YearMonth, months: ClosedRange<YearMonth>): TableFilter {
        if (!canStep) return this
        val next = month?.firstDay?.plus(delta, DateTimeUnit.MONTH)?.yearMonth ?: last
        return copy(month = next.coerceIn(months))
    }
}

internal object TableMonths {
    /** From the month of the first operation to the last month with planned occurrences. */
    fun range(earliestOperation: LocalDate?, today: LocalDate): ClosedRange<YearMonth> =
        minOf(earliestOperation?.yearMonth ?: today.yearMonth, today.yearMonth)..RecurringPlan.feedHorizon(today).yearMonth

    /** Newest first. */
    fun list(range: ClosedRange<YearMonth>): List<YearMonth> =
        generateSequence(range.endInclusive) { month -> if (month > range.start) month.minusMonth() else null }.toList()
}

/** All to be sorted out and all that wait for «Провести», whatever the chips. */
internal data class TableCounters(val uncategorized: Int, val awaiting: Int) {
    companion object {
        fun of(uncategorizedIds: Set<OperationId>, expected: List<PlannedOccurrence>, today: LocalDate) =
            TableCounters(uncategorizedIds.size, expected.count { it.isDue(today) })
    }
}

/** [filter] with all it needs to look at one row after another. */
internal class TableMatcher(
    private val filter: TableFilter,
    categories: List<Category>,
    private val names: FeedSearch.Names,
    private val uncategorizedIds: Set<OperationId>,
    private val today: LocalDate,
) {
    val search: FeedSearch = FeedSearch.of(filter.query)
    private val categoryIds = FeedFilter(categoryId = filter.categoryId).categoryIds(categories)

    fun accepts(row: TableRow): Boolean =
        row.operation?.let(::accepts) ?: row.occurrence?.let(::accepts) ?: false

    fun accepts(operation: Operation): Boolean {
        val inView = when (filter.view) {
            TableView.All -> true
            TableView.Uncategorized -> operation.id in uncategorizedIds
            TableView.Awaiting -> false
        }
        return inView &&
            (filter.allTime || operation.date.yearMonth == filter.month) &&
            (filter.accountId == null || filter.accountId in operation.details.accountIds()) &&
            (categoryIds == null || operation.details.categoryId() in categoryIds) &&
            (filter.kind == null || operation.details.kind == filter.kind) &&
            (filter.tagId == null || filter.tagId in operation.tagIds) &&
            search.matches(operation, names)
    }

    /** Rules have no tags, and the search looks for what happened: both hide the occurrences. */
    fun accepts(occurrence: PlannedOccurrence): Boolean {
        val details = occurrence.rule.details
        val inView = when (filter.view) {
            TableView.All -> true
            TableView.Uncategorized -> false
            TableView.Awaiting -> occurrence.isDue(today)
        }
        return inView && search.isEmpty && filter.tagId == null &&
            (filter.allTime || inMonth(occurrence)) &&
            (filter.accountId == null || filter.accountId in details.accountIds()) &&
            (categoryIds == null || details.categoryId() in categoryIds) &&
            (filter.kind == null || details.kind == filter.kind)
    }

    /** An overdue occurrence of a past month waits in the current one; a past month shows none. */
    private fun inMonth(occurrence: PlannedOccurrence): Boolean {
        val shown = filter.month ?: return true
        val own = occurrence.date.yearMonth
        val current = today.yearMonth
        return if (shown == current) own <= current else shown > current && own == shown
    }
}
