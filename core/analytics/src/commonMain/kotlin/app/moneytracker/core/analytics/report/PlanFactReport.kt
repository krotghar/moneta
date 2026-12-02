package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.plusMonths
import app.moneytracker.core.budget.BudgetMonth
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.Money
import kotlinx.datetime.YearMonth

sealed interface PlanFactReport {
    /** The budget has no start month. */
    data object BudgetNotStarted : PlanFactReport

    /** [months] are the four months ending with the last month of the period. */
    data class Ready(
        val months: List<YearMonth>,
        val envelopes: List<EnvelopePlanFact>,
        val totals: List<PlanFactCell>,
    ) : PlanFactReport
}

data class EnvelopePlanFact(
    val categoryId: CategoryId,
    val cells: List<PlanFactCell>,
    /** Shown months where spending exceeded the allocation. */
    val overspentMonths: Int,
    /** Over the allocation in at least three of the four shown months. */
    val isStableOverspending: Boolean,
    /** Average spending over the full months shown. */
    val averageSpent: Money,
    val allocatedLast: Money,
)

/** [spent] is `-activity` of the budget envelope (refunds subtracted); [spentRatio] is `null` without an allocation. */
data class PlanFactCell(
    val month: YearMonth,
    val allocated: Money,
    val spent: Money,
    val spentRatio: Double?,
    val isPartial: Boolean,
)

private const val SHOWN_MONTHS = 4
private const val STABLE_OVERSPENDING = 3

fun AnalyticsBook.planFact(period: AnalyticsPeriod): PlanFactReport {
    val last = period.lastMonth
    val ledger = ledger(last) ?: return PlanFactReport.BudgetNotStarted
    val months = monthRange(last.plusMonths(-(SHOWN_MONTHS - 1)), last)
    val byMonth = months.map { month ->
        when (val data = ledger.month(month)) {
            is BudgetMonth.Active -> data.envelopes.associate {
                it.categoryId to (it.allocated.total.amountMinor to -it.activity.total.amountMinor)
            }
            is BudgetMonth.BeforeStart -> data.envelopes.associate {
                it.categoryId to (it.allocated.total.amountMinor to -it.activity.total.amountMinor)
            }
        }
    }
    fun cell(month: YearMonth, allocated: Long, spent: Long) = PlanFactCell(
        month, money(allocated), money(spent), if (allocated > 0) spent.toDouble() / allocated else null, month.lastDay > today,
    )
    val ids = byMonth.flatMap { it.keys }.toSet()
    val envelopes = ids.mapNotNull { id ->
        val values = byMonth.map { it[id] ?: (0L to 0L) }
        if (values.all { it.first == 0L && it.second == 0L }) return@mapNotNull null
        val cells = months.indices.map { cell(months[it], values[it].first, values[it].second) }
        val overspent = cells.count { (it.spentRatio ?: 0.0) > 1.0 }
        val fullSpent = cells.filter { !it.isPartial }.map { it.spent.amountMinor }
        EnvelopePlanFact(
            categoryId = id,
            cells = cells,
            overspentMonths = overspent,
            isStableOverspending = overspent >= STABLE_OVERSPENDING,
            averageSpent = money(if (fullSpent.isEmpty()) 0L else roundDiv(fullSpent.sum(), fullSpent.size)),
            allocatedLast = cells.last().allocated,
        )
    }.sortedByDescending { envelope -> envelope.cells.sumOf { it.spent.amountMinor } }
    val totals = months.indices.map { index ->
        cell(months[index], byMonth[index].values.sumOf { it.first }, byMonth[index].values.sumOf { it.second })
    }
    return PlanFactReport.Ready(months, envelopes, totals)
}
