package app.moneta.core.analytics.report

import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.FlowType
import app.moneta.core.analytics.PeriodClip
import app.moneta.core.analytics.baseThrough
import app.moneta.core.analytics.clip
import app.moneta.core.analytics.merge
import app.moneta.core.analytics.signedExpense
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.yearMonth
import kotlin.math.abs

/** The review of a month or a year: ready reports put together, the comparison is with the base up to the same day. */
data class PeriodReview(
    val clip: PeriodClip,
    /** There is at least one flow in the period up to [PeriodClip.through]. */
    val hasFlows: Boolean,
    val totals: IncomeExpense,
    /** The previous period, when the history reaches back to all of it. */
    val base: AnalyticsPeriod?,
    val baseTotals: IncomeExpense?,
    val income: Delta?,
    val expense: Delta?,
    val savings: Delta?,
    val averageSavingsRate: Double?,
    /** Full months of the history the average is over. */
    val averageMonths: Int,
    /** The date of the first operation of the book. */
    val historyStart: LocalDate?,
    val rising: CategoryDelta?,
    val falling: CategoryDelta?,
    val largest: CategoryShare?,
    /** The biggest expense that is not a transfer into savings. */
    val biggestExpense: TopOperation?,
    val records: PeriodRecords,
)

data class DayAmount(val date: LocalDate, val amount: Money)

data class PeriodRecords(
    /** The day with the biggest net expense, transfers into savings left out. */
    val maxDay: DayAmount?,
    /** Days of the history up to [PeriodClip.through] with no net expense (transfers into savings left out). */
    val noSpendDays: Int,
    /** Days of the period from the start of the history (or of the period) up to [PeriodClip.through]. */
    val elapsedDays: Int,
    /** A year only. */
    val maxMonth: IncomeExpenseMonth?,
    /** A year only: among the full months of the history (the first one only if it began on the 1st), at least two. */
    val minMonth: IncomeExpenseMonth?,
    /** A year only: among the full months of the history, when there are at least two. */
    val bestSavingsMonth: IncomeExpenseMonth?,
    /**
     * A month only: its savings rate is positive and the best of the full months of the history in the last twelve
     * (at least three); the number of months compared. `null` — it is not.
     */
    val bestSavingsOfMonths: Int?,
)

private const val REVIEW_WINDOW_MONTHS = 12
private const val BEST_RATE_MIN_MONTHS = 3

/** Net expense of the review by top category with transfers into savings left out, and the number of expenses. */
private class ReviewSpend(val net: Map<CategoryId, Long>, val counts: Map<CategoryId, Int>)

private fun AnalyticsBook.reviewSpend(from: LocalDate, through: LocalDate): ReviewSpend {
    val net = HashMap<CategoryId, Long>()
    val counts = HashMap<CategoryId, Int>()
    if (from > through) return ReviewSpend(net, counts)
    for (month in monthRange(from.yearMonth, through.yearMonth)) {
        for (flow in byMonth[month]?.flows.orEmpty()) {
            if (flow.date < from || flow.date > through || flow.type == FlowType.INCOME || flow.isSavingsTransfer) continue
            net.merge(flow.topCategoryId, flow.signedExpense(), Long::plus)
            if (flow.type == FlowType.EXPENSE) counts.merge(flow.topCategoryId, 1, Int::plus)
        }
    }
    return ReviewSpend(net, counts)
}

/** The categories of a review, transfers into savings left out; each list starts with the biggest. */
data class ReviewCategories(
    val largest: List<CategoryShare>,
    /** Against the previous period up to the same day, from [COMPARE_THRESHOLD_UNITS] on; empty without that history. */
    val rising: List<CategoryDelta>,
    val falling: List<CategoryDelta>,
)

fun AnalyticsBook.reviewCategories(period: AnalyticsPeriod): ReviewCategories {
    val clip = period.clip(today)
    val current = reviewSpend(period.from, clip.through)
    val total = current.net.values.sum()
    val largest = current.net.entries.filter { it.value > 0 }
        .sortedWith(compareByDescending<Map.Entry<CategoryId, Long>> { it.value }.thenBy { it.key.value.toString() })
        .map { (id, amount) ->
            CategoryShare(id, money(amount), if (total > 0) amount.toDouble() / total else 0.0, current.counts[id] ?: 0, null)
        }
    if (clip.isFuture || basePeriods(period, ComparisonBase.PREVIOUS) == null) return ReviewCategories(largest, emptyList(), emptyList())
    val base = period.shift(-1)
    val previous = reviewSpend(base.from, baseThrough(base, clip)).net
    val threshold = minorThreshold(COMPARE_THRESHOLD_UNITS)
    val moved = (current.net.keys + previous.keys)
        .map { id -> id to delta(previous[id] ?: 0L, current.net[id] ?: 0L) }
        .filter { abs(it.second.diff.amountMinor) >= threshold }
        .sortedWith(compareByDescending<Pair<CategoryId, Delta>> { abs(it.second.diff.amountMinor) }.thenBy { it.first.value.toString() })
    val patterns = recurring().patterns
    return ReviewCategories(
        largest = largest,
        rising = moved.filter { it.second.diff.amountMinor > 0 }.map { (id, delta) ->
            CategoryDelta(id, delta, if (delta.isNew) DeltaHint.NewCategory else priceIncrease(patterns, id, period))
        },
        falling = moved.filter { it.second.diff.amountMinor < 0 }.map { (id, delta) -> CategoryDelta(id, delta, null) },
    )
}

/** Needs a [AnalyticsPeriod.Month] or a [AnalyticsPeriod.Year]. */
fun AnalyticsBook.periodReview(period: AnalyticsPeriod): PeriodReview {
    require(period is AnalyticsPeriod.Month || period is AnalyticsPeriod.Year) { "Review is for a month or a year: $period" }
    val clip = period.clip(today)
    val report = incomeExpense(period, REVIEW_WINDOW_MONTHS)

    val base = if (!clip.isFuture && basePeriods(period, ComparisonBase.PREVIOUS) != null) period.shift(-1) else null
    val baseRange = base?.let { it to baseThrough(it, clip) }
    val baseTotals = baseRange?.let { (from, through) -> incomeExpense(AnalyticsPeriod.Custom(from.from, through), 1).totals }

    val start = historyStart
    val live = report.months.filter { month ->
        start != null && month.month >= start.yearMonth && month.month <= clip.through.yearMonth
    }
    val full = live.filter { !it.isPartial }
    val isYear = period is AnalyticsPeriod.Year

    val days = HashMap<LocalDate, Long>()
    var hasFlows = false
    if (!clip.isFuture) {
        for (month in monthRange(period.from.yearMonth, clip.through.yearMonth)) {
            for (flow in byMonth[month]?.flows.orEmpty()) {
                if (flow.date < period.from || flow.date > clip.through) continue
                hasFlows = true
                if (!flow.isSavingsTransfer) days.merge(flow.date, flow.signedExpense(), Long::plus)
            }
        }
    }
    val maxDay = days.entries
        .filter { it.value > 0 }
        .minWithOrNull(compareByDescending<Map.Entry<LocalDate, Long>> { it.value }.thenBy { it.key })
        ?.let { DayAmount(it.key, money(it.value)) }
    val spendDays = days.values.count { it > 0 }
    val countFrom = if (start == null) period.from else maxOf(period.from, start)
    val elapsedDays = if (clip.isFuture || countFrom > clip.through) 0 else countFrom.daysUntil(clip.through) + 1

    val completeMonths = full.filter { start != null && (it.month > start.yearMonth || start.day == 1) }
    val rates = completeMonths.mapNotNull { month -> month.values.savingsRate?.let { month to it } }
    val bestOfMonths = rates.maxByOrNull { it.second }?.let { (best, rate) ->
        rates.size.takeIf {
            !isYear && it >= BEST_RATE_MIN_MONTHS && rate > 0 && best.month == period.lastMonth && rates.count { r -> r.second == rate } == 1
        }
    }

    val categories = reviewCategories(period)

    return PeriodReview(
        clip = clip,
        hasFlows = hasFlows,
        totals = report.totals,
        base = base,
        baseTotals = baseTotals,
        income = baseTotals?.let { delta(it.income.amountMinor, report.totals.income.amountMinor) },
        expense = baseTotals?.let { delta(it.expense.amountMinor, report.totals.expense.amountMinor) },
        savings = baseTotals?.let { delta(it.savings.amountMinor, report.totals.savings.amountMinor) },
        averageSavingsRate = report.averageSavingsRate,
        averageMonths = full.size,
        historyStart = start,
        rising = categories.rising.firstOrNull(),
        falling = categories.falling.firstOrNull(),
        largest = categories.largest.firstOrNull().takeIf { base == null },
        biggestExpense = top(period, TopKind.EXPENSES, limit = Int.MAX_VALUE).rows.firstOrNull { !it.flow.isSavingsTransfer },
        records = PeriodRecords(
            maxDay = maxDay,
            noSpendDays = elapsedDays - spendDays,
            elapsedDays = elapsedDays,
            maxMonth = if (isYear) live.filter { it.values.expense.amountMinor > 0 }.maxByOrNull { it.values.expense.amountMinor } else null,
            minMonth = if (isYear && completeMonths.size >= 2) completeMonths.minByOrNull { it.values.expense.amountMinor } else null,
            bestSavingsMonth = if (isYear && rates.size >= 2) rates.maxByOrNull { it.second }?.first else null,
            bestSavingsOfMonths = bestOfMonths,
        ),
    )
}
