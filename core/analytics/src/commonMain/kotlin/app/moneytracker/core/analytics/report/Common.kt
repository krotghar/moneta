package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.FlowType
import app.moneytracker.core.analytics.baseThrough
import app.moneytracker.core.analytics.clip
import app.moneytracker.core.analytics.plusMonths
import app.moneytracker.core.analytics.yearAgo
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.CurrencyMinorUnits
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.tag.TagId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import kotlin.math.abs

/** What the period is compared with: the previous one, the average of the three before it, or the same one a year ago. */
enum class ComparisonBase { PREVIOUS, AVERAGE_3, YEAR_AGO }

/** [ratio] = diff / base, `null` when the base is zero; [isNew] — nothing in the base, something now. */
data class Delta(val base: Money, val current: Money, val diff: Money, val ratio: Double?, val isNew: Boolean)

data class MonthAmount(val month: YearMonth, val amount: Money, val isPartial: Boolean)

internal class BaseSpend(
    val byTop: Map<CategoryId, Long>,
    val byEnvelope: Map<CategoryId, Long>,
    val total: Long,
)

internal fun AnalyticsBook.money(minor: Long): Money = Money(minor, mainCurrency)

internal fun AnalyticsBook.delta(base: Long, current: Long): Delta = Delta(
    base = money(base),
    current = money(current),
    diff = money(current - base),
    ratio = if (base != 0L) (current - base).toDouble() / base else null,
    isNew = base == 0L && current > 0L,
)

/** Rounds half away from zero. */
internal fun roundDiv(value: Long, divisor: Int): Long {
    val sign = if (value < 0) -1 else 1
    return sign * ((2 * abs(value) + divisor) / (2L * divisor))
}

/** [threshold] units of the main currency in minor units. */
internal fun AnalyticsBook.minorThreshold(units: Long): Long {
    var result = units
    repeat(CurrencyMinorUnits.of(mainCurrency)) { result *= 10 }
    return result
}

/** The periods a [base] stands for, or `null` when the history does not reach back to all of them. */
internal fun AnalyticsBook.basePeriods(period: AnalyticsPeriod, base: ComparisonBase): List<AnalyticsPeriod>? {
    val periods = when (base) {
        ComparisonBase.PREVIOUS -> listOf(period.shift(-1))
        ComparisonBase.AVERAGE_3 -> (1..3).map { period.shift(-it) }
        ComparisonBase.YEAR_AGO -> listOf(period.yearAgo())
    }
    val start = historyStart?.yearMonth?.firstDay ?: return null
    return periods.takeIf { list -> list.none { it.from < start } }
}

/** Net spending of the base (an average for [ComparisonBase.AVERAGE_3]) up to the same ordinal day; `null` — no history. */
internal fun AnalyticsBook.baseSpend(period: AnalyticsPeriod, base: ComparisonBase, tagId: TagId?): BaseSpend? {
    val periods = basePeriods(period, base) ?: return null
    val clip = period.clip(today)
    val byTop = HashMap<CategoryId, Long>()
    val byEnvelope = HashMap<CategoryId, Long>()
    for (basePeriod in periods) {
        val through = baseThrough(basePeriod, clip)
        spend(basePeriod.from, through, tagId, byTop = true).forEach { (id, sum) -> byTop.merge(id, sum, Long::plus) }
        spend(basePeriod.from, through, tagId, byTop = false).forEach { (id, sum) -> byEnvelope.merge(id, sum, Long::plus) }
    }
    val n = periods.size
    val total = byTop.values.sum()
    return BaseSpend(
        byTop.mapValues { roundDiv(it.value, n) },
        byEnvelope.mapValues { roundDiv(it.value, n) },
        roundDiv(total, n),
    )
}

internal fun AnalyticsBook.periodSpend(period: AnalyticsPeriod, tagId: TagId?, byTop: Boolean = true): Map<CategoryId, Long> =
    period.clip(today).let { spend(period.from, it.through, tagId, byTop) }

/** The months from [first] to [last], both included. */
internal fun monthRange(first: YearMonth, last: YearMonth): List<YearMonth> {
    val result = ArrayList<YearMonth>()
    var month = first
    while (month <= last) {
        result += month
        month = month.plusMonths(1)
    }
    return result
}

/** Expense flows (not refunds) under [period], optionally one tag, grouped by top category. */
internal fun AnalyticsBook.operationCounts(period: AnalyticsPeriod, tagId: TagId?): Map<CategoryId, Int> {
    val through = period.clip(today).through
    val counts = HashMap<CategoryId, Int>()
    for (month in monthRange(period.from.yearMonth, through.yearMonth)) {
        for (flow in byMonth[month]?.flows.orEmpty()) {
            if (flow.type != FlowType.EXPENSE || flow.date < period.from || flow.date > through) continue
            if (tagId != null && tagId !in flow.tagIds) continue
            counts.merge(flow.topCategoryId, 1, Int::plus)
        }
    }
    return counts
}
