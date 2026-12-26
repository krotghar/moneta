package app.moneta.core.analytics.report

import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.plusMonths
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth

/** Net expense by category and month: the same figures as [categories] and [category] give for each of [months]. */
data class CategoryMonthsReport(
    val months: List<YearMonth>,
    /** Top-level categories with spending in the window, the biggest over it first. */
    val rows: List<CategoryMonths>,
    val totals: List<MonthAmount>,
)

/**
 * [children] are the subcategories with spending in the window and, as [isParentItself], the operations of the category
 * without one; empty when there is nothing to split.
 */
data class CategoryMonths(
    val categoryId: CategoryId,
    val isParentItself: Boolean,
    val cells: List<MonthAmount>,
    /** Over the ended months of the window within the history; `null` with fewer than two of them. */
    val average: Money?,
    val children: List<CategoryMonths> = emptyList(),
) {
    /** How many times the usual month the [cell] is; `null` without a positive average or spending. */
    fun ratio(cell: MonthAmount): Double? {
        val usual = average?.amountMinor?.takeIf { it > 0 } ?: return null
        return if (cell.amount.amountMinor > 0) cell.amount.amountMinor.toDouble() / usual else null
    }
}

private const val AVERAGE_MIN_MONTHS = 2

/** The window of [count] months ending with [last]. */
fun AnalyticsBook.categoryMonths(last: YearMonth, count: Int = 6): CategoryMonthsReport {
    val months = monthRange(last.plusMonths(-(count - 1)), last)
    val start = historyStart?.yearMonth
    val ended = months.indices.filter { start != null && months[it] >= start && months[it].lastDay < today }
    fun rowOf(id: CategoryId, own: Boolean, amounts: List<Long>, children: List<CategoryMonths> = emptyList()) = CategoryMonths(
        categoryId = id,
        isParentItself = own,
        cells = months.mapIndexed { index, month -> MonthAmount(month, money(amounts[index]), month.lastDay > today) },
        average = if (ended.size < AVERAGE_MIN_MONTHS) null else money(roundDiv(ended.sumOf { amounts[it] }, ended.size)),
        children = children,
    )
    fun amountsBy(byTop: Boolean): Map<CategoryId, List<Long>> {
        val spends = months.map { spend(it.firstDay, minOf(it.lastDay, today), null, byTop) }
        return spends.flatMap { it.keys }.toSet()
            .associateWith { id -> spends.map { it[id] ?: 0L } }
            .filterValues { amounts -> amounts.any { it != 0L } }
    }
    val byTop = amountsBy(byTop = true)
    val byEnvelope = amountsBy(byTop = false)
    val rows = byTop.map { (top, amounts) ->
        val within = byEnvelope.filterKeys { isWithin(it, top) }
        val children = if (within.keys.all { it == top }) {
            emptyList()
        } else {
            within.map { (id, own) -> rowOf(id, own = id == top, own) }.sortedByWindow()
        }
        rowOf(top, own = false, amounts, children)
    }.sortedByWindow()
    val totals = months.mapIndexed { index, month -> MonthAmount(month, money(byTop.values.sumOf { it[index] }), month.lastDay > today) }
    return CategoryMonthsReport(months, rows, totals)
}

private fun List<CategoryMonths>.sortedByWindow(): List<CategoryMonths> =
    sortedWith(compareByDescending<CategoryMonths> { row -> row.cells.sumOf { it.amount.amountMinor } }.thenBy { it.categoryId.value.toString() })
