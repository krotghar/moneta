package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.FlowType
import app.moneytracker.core.analytics.PeriodClip
import app.moneytracker.core.analytics.baseThrough
import app.moneytracker.core.analytics.clip
import app.moneytracker.core.analytics.signedExpense
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth
import kotlin.math.roundToLong

/**
 * Why a category grew: [frequencyEffect] — what the change in the number of operations alone would cost at the base
 * ticket, [ticketEffect] — the rest; they add up to [delta]`.diff` exactly. Operations are counted over EXPENSE flows.
 */
data class WhyReport(
    val categoryId: CategoryId,
    val clip: PeriodClip,
    val base: ComparisonBase,
    val delta: Delta,
    /** The average number of operations of the base periods. */
    val countBase: Double,
    val countCurrent: Int,
    val ticketBase: Money?,
    val ticketCurrent: Money?,
    val frequencyEffect: Money,
    val ticketEffect: Money,
    val subcategories: List<SubcategoryShare>,
    val payees: List<PayeeDelta>,
    val operationsWithPayee: Int,
    val operationCount: Int,
)

data class PayeeDelta(val payeeId: PayeeId, val delta: Delta)

private class Slice(val count: Int, val withPayee: Int, val byPayee: Map<PayeeId, Long>)

private fun AnalyticsBook.slice(from: LocalDate, to: LocalDate, top: CategoryId): Slice {
    var count = 0
    var withPayee = 0
    val byPayee = HashMap<PayeeId, Long>()
    for (month in monthRange(from.yearMonth, to.yearMonth)) {
        for (flow in byMonth[month]?.flows.orEmpty()) {
            if (flow.date < from || flow.date > to || flow.type == FlowType.INCOME || flow.topCategoryId != top) continue
            if (flow.type == FlowType.EXPENSE) {
                count++
                if (flow.payeeId != null) withPayee++
            }
            flow.payeeId?.let { byPayee.merge(it, flow.signedExpense(), Long::plus) }
        }
    }
    return Slice(count, withPayee, byPayee)
}

fun AnalyticsBook.why(
    categoryId: CategoryId,
    period: AnalyticsPeriod,
    base: ComparisonBase = ComparisonBase.AVERAGE_3,
): WhyReport? {
    val periods = basePeriods(period, base) ?: return null
    val baseSpend = baseSpend(period, base, null) ?: return null
    val clip = period.clip(today)
    val detail = category(categoryId, period, base)
    val baseAmount = baseSpend.byTop[categoryId] ?: 0L
    val currentAmount = detail.amount.amountMinor

    val baseSlices = periods.map { slice(it.from, baseThrough(it, clip), categoryId) }
    val countBase = baseSlices.sumOf { it.count }.toDouble() / periods.size
    val current = slice(period.from, clip.through, categoryId)
    val diff = currentAmount - baseAmount
    val frequency = if (countBase > 0) (current.count * baseAmount / countBase).roundToLong() - baseAmount else diff

    val basePayees = HashMap<PayeeId, Long>()
    baseSlices.forEach { slice -> slice.byPayee.forEach { (id, sum) -> basePayees.merge(id, sum, Long::plus) } }
    val payees = (current.byPayee.keys + basePayees.keys).map { id ->
        PayeeDelta(id, delta(roundDiv(basePayees[id] ?: 0L, periods.size), current.byPayee[id] ?: 0L))
    }.filter { it.delta.diff.amountMinor != 0L }.sortedByDescending { it.delta.diff.amountMinor }

    return WhyReport(
        categoryId = categoryId,
        clip = clip,
        base = base,
        delta = delta(baseAmount, currentAmount),
        countBase = countBase,
        countCurrent = current.count,
        ticketBase = if (countBase > 0) money((baseAmount / countBase).roundToLong()) else null,
        ticketCurrent = if (current.count > 0) money(roundDiv(currentAmount, current.count)) else null,
        frequencyEffect = money(frequency),
        ticketEffect = money(diff - frequency),
        subcategories = detail.subcategories,
        payees = payees,
        operationsWithPayee = current.withPayee,
        operationCount = current.count,
    )
}
