package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.monthsUntil
import app.moneytracker.core.analytics.plusMonths
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.Money
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import kotlin.math.roundToLong

enum class TrendDirection { RISING, FALLING, NONE }

/**
 * [slopePerMonth] — the least squares line over the six months; [trendStart] and [trendEnd] — its points on the first
 * and the last month; [streakMonths] — months in a row the category grew (fell) up to the end of the window.
 */
data class CategoryTrend(
    val categoryId: CategoryId,
    val direction: TrendDirection,
    val slopePerMonth: Money,
    val average: Money,
    val slopeToAverage: Double,
    val streakMonths: Int,
    /** The last `spanMonths` months ending with the window. */
    val series: List<MonthAmount>,
    val trendStart: Money,
    val trendEnd: Money,
)

sealed interface TrendsReport {
    data class NotEnoughHistory(val fullMonths: Int, val required: Int = TREND_MONTHS) : TrendsReport

    /** [window] — six full months; [withoutTrend] — categories above the threshold with no steady direction. */
    data class Ready(
        val window: List<YearMonth>,
        val rising: List<CategoryTrend>,
        val falling: List<CategoryTrend>,
        val withoutTrend: List<CategoryId>,
    ) : TrendsReport
}

const val TREND_MONTHS = 6

/** Categories whose average monthly spending is below this many units of the main currency are not shown. */
const val TREND_MIN_AVERAGE_UNITS = 5_000L

private const val STEADY_STEPS = 4

private class TrendCalc(val window: List<YearMonth>, val rows: Map<CategoryId, CategoryTrend>)

private sealed interface TrendOutcome {
    class Short(val report: TrendsReport.NotEnoughHistory) : TrendOutcome
    class Calculated(val calc: TrendCalc) : TrendOutcome
}

private fun AnalyticsBook.trendCalc(period: AnalyticsPeriod, spanMonths: Int): TrendOutcome {
    val last = period.lastMonth
    val windowEnd = if (last.lastDay < today) last else last.plusMonths(-1)
    val have = historyStart?.let { maxOf(0, it.yearMonth.monthsUntil(windowEnd) + 1) } ?: 0
    if (have < TREND_MONTHS) return TrendOutcome.Short(TrendsReport.NotEnoughHistory(have))
    val window = monthRange(windowEnd.plusMonths(-(TREND_MONTHS - 1)), windowEnd)
    val seriesMonths = monthRange(windowEnd.plusMonths(-(maxOf(spanMonths, TREND_MONTHS) - 1)), windowEnd)
    val byMonth = seriesMonths.associateWith { spend(it.firstDay, it.lastDay, null) }
    val categories = window.flatMap { byMonth.getValue(it).keys }.toSet()
    val threshold = minorThreshold(TREND_MIN_AVERAGE_UNITS)
    val rows = HashMap<CategoryId, CategoryTrend>()
    for (id in categories) {
        val values = window.map { byMonth.getValue(it)[id] ?: 0L }
        val average = roundDiv(values.sum(), TREND_MONTHS)
        if (average < threshold) continue
        val weighted = values.indices.sumOf { (2L * it - 5) * values[it] }
        val slope = roundDiv(weighted, 35)
        val exactSlope = weighted / 35.0
        val meanValue = values.sum() / TREND_MONTHS.toDouble()
        val intercept = meanValue - exactSlope * 2.5
        val ups = (0 until values.size - 1).count { values[it + 1] > values[it] }
        val downs = (0 until values.size - 1).count { values[it + 1] < values[it] }
        val direction = when {
            slope > 0 && ups >= STEADY_STEPS -> TrendDirection.RISING
            slope < 0 && downs >= STEADY_STEPS -> TrendDirection.FALLING
            else -> TrendDirection.NONE
        }
        var streak = 0
        var index = values.size - 1
        while (index > 0 && direction != TrendDirection.NONE &&
            (if (direction == TrendDirection.RISING) values[index] > values[index - 1] else values[index] < values[index - 1])
        ) {
            streak++
            index--
        }
        rows[id] = CategoryTrend(
            categoryId = id,
            direction = direction,
            slopePerMonth = money(slope),
            average = money(average),
            slopeToAverage = if (average != 0L) slope.toDouble() / average else 0.0,
            streakMonths = streak,
            series = seriesMonths.map { MonthAmount(it, money(byMonth.getValue(it)[id] ?: 0L), it.lastDay > today) },
            trendStart = money(intercept.roundToLong()),
            trendEnd = money((intercept + 5 * exactSlope).roundToLong()),
        )
    }
    return TrendOutcome.Calculated(TrendCalc(window, rows))
}

/** Six full months ending with the last month of the period (or the one before it while it is not over). */
fun AnalyticsBook.trends(period: AnalyticsPeriod, spanMonths: Int = TREND_MONTHS): TrendsReport {
    val calc = when (val outcome = trendCalc(period, spanMonths)) {
        is TrendOutcome.Short -> return outcome.report
        is TrendOutcome.Calculated -> outcome.calc
    }
    val rows = calc.rows.values
    return TrendsReport.Ready(
        window = calc.window,
        rising = rows.filter { it.direction == TrendDirection.RISING }.sortedByDescending { it.slopePerMonth.amountMinor },
        falling = rows.filter { it.direction == TrendDirection.FALLING }.sortedBy { it.slopePerMonth.amountMinor },
        withoutTrend = rows.filter { it.direction == TrendDirection.NONE }.map { it.categoryId },
    )
}

internal fun AnalyticsBook.trendOf(categoryId: CategoryId, period: AnalyticsPeriod): CategoryTrend? =
    (trendCalc(period, TREND_MONTHS) as? TrendOutcome.Calculated)?.calc?.rows?.get(categoryId)
