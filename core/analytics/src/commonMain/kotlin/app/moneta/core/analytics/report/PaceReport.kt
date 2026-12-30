package app.moneta.core.analytics.report

import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsFlow
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.FlowType
import app.moneta.core.analytics.plusMonths
import app.moneta.core.analytics.signedExpense
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlin.math.abs

enum class PaceBase { PREVIOUS_MONTH, AVERAGE_3, YEAR_AGO }

/** [PAID] — spent exactly what was in the envelope (a bill paid as planned): neither ahead of the month nor a warning. */
enum class PaceStatus { EVEN, FASTER, SLOWER, NO_ALLOCATION, PAID }

/** Spending counts as even while it differs from the share of the month that has passed by no more than this. */
const val PACE_EVEN_TOLERANCE = 0.10

/** The share of what the envelope had this month spent above which it shows a warning. */
const val PACE_WARNING_RATIO = 0.9

/**
 * Spending of the last month of the period by day. [cumulative] covers days 1..[through]; [baseCumulative] covers
 * the whole month: day d is the base total by min(d, length of the base month), averaged over [baseMonthsUsed] months;
 * the last day against [PaceBase.YEAR_AGO] is the whole base month, 29 February included.
 */
data class PaceReport(
    val month: YearMonth,
    val through: LocalDate,
    val elapsedRatio: Double,
    val spent: Money,
    val cumulative: List<Money>,
    val base: PaceBase,
    val baseMonthsUsed: Int,
    val baseCumulative: List<Money>,
    val baseThroughDay: Money?,
    /** The same day of the previous month or of the month a year ago; `null` for the average. */
    val baseDate: LocalDate?,
    val delta: Delta?,
    /** Empty while the budget has no start month or the month is before it. */
    val envelopes: List<EnvelopePace>,
    /** Net spending of the month without a category: no envelope, so not in [envelopes]; zero without a budget. */
    val uncategorizedSpent: Money,
)

/**
 * [budget] is what the envelope had this month (8.6, as YNAB's Available): carryover + allocated + group coverage, so
 * [budget] − [spent] is its «Доступно» on the budget screen. [spent] is net of refunds.
 */
data class EnvelopePace(
    val categoryId: CategoryId,
    val budget: Money,
    val spent: Money,
    val spentRatio: Double?,
    val elapsedRatio: Double,
    val status: PaceStatus,
    val isWarning: Boolean,
)

/** [budget] and [remaining] as in [EnvelopePace]: [remaining] is the envelope's «Доступно». */
data class EnvelopePaceDetail(
    val categoryId: CategoryId,
    val budget: Money,
    val spent: Money,
    val cumulative: List<Money>,
    val baseCumulative: List<Money>,
    val baseThroughDay: Money?,
    val remaining: Money,
    val daysLeft: Int,
)

private fun AnalyticsBook.dailyNet(month: YearMonth, only: CategoryId?): LongArray {
    val result = LongArray(month.lastDay.day)
    val agg = byMonth[month] ?: return result
    if (only == null) return agg.dailyExpense.copyOf()
    for (flow in agg.flows) if (flow.type != FlowType.INCOME && flow.categoryId == only) result[flow.date.day - 1] += flow.signedExpense()
    return result
}

private fun LongArray.cumulativeUntil(days: Int): List<Long> {
    var sum = 0L
    return (0 until days).map { index -> (sum + (getOrNull(index) ?: 0L)).also { sum = it } }
}

private class PaceBaseData(val monthsUsed: Int, val cumulative: List<Long>, val month: YearMonth?)

/** The day of [baseMonth] that [day] of [month] is compared with. */
private fun baseDay(day: Int, month: YearMonth, baseMonth: YearMonth, base: PaceBase): Int {
    val last = baseMonth.lastDay.day
    return if (base == PaceBase.YEAR_AGO && day == month.lastDay.day) last else minOf(day, last)
}

private fun AnalyticsBook.paceBase(month: YearMonth, base: PaceBase, only: CategoryId?): PaceBaseData {
    val first = historyStart?.yearMonth
    val candidates = when (base) {
        PaceBase.PREVIOUS_MONTH -> listOf(month.plusMonths(-1))
        PaceBase.AVERAGE_3 -> (1..3).map { month.plusMonths(-it) }
        PaceBase.YEAR_AGO -> listOf(month.plusMonths(-12))
    }
    val used = candidates.filter { first != null && it >= first }
    if (used.isEmpty()) return PaceBaseData(0, emptyList(), null)
    val length = month.lastDay.day
    val curves = used.map { baseMonth ->
        val full = dailyNet(baseMonth, only).cumulativeUntil(baseMonth.lastDay.day)
        (1..length).map { day -> full[baseDay(day, month, baseMonth, base) - 1] }
    }
    val averaged = (0 until length).map { day -> roundDiv(curves.sumOf { it[day] }, used.size) }
    return PaceBaseData(used.size, averaged, used.first().takeIf { base != PaceBase.AVERAGE_3 })
}

private fun AnalyticsBook.elapsed(month: YearMonth): Int {
    val through = minOf(today, month.lastDay)
    return if (through < month.firstDay) 0 else month.firstDay.daysUntil(through) + 1
}

fun AnalyticsBook.pace(period: AnalyticsPeriod, base: PaceBase = PaceBase.PREVIOUS_MONTH): PaceReport {
    val month = period.lastMonth
    val length = month.lastDay.day
    val elapsedDays = elapsed(month)
    val through = if (elapsedDays == 0) month.firstDay else month.firstDay.plus(elapsedDays - 1, DateTimeUnit.DAY)
    val cumulative = dailyNet(month, null).cumulativeUntil(elapsedDays)
    val baseData = paceBase(month, base, null)
    val spent = cumulative.lastOrNull() ?: 0L
    val baseThroughDay = baseData.cumulative.getOrNull(elapsedDays - 1)
    val elapsedRatio = elapsedDays.toDouble() / length

    val active = ledger(month)?.month(month) as? BudgetMonth.Active
    val uncategorized = active?.envelopes.orEmpty().firstOrNull { it.categoryId == CategoryId.UNCATEGORIZED }
    // «Без категории» is no envelope (8.6): its spending counts in the month's total, not as a row.
    val envelopes = active?.envelopes.orEmpty().filter { it.categoryId != CategoryId.UNCATEGORIZED }.mapNotNull { envelope ->
        val spentHere = -envelope.activity.total.amountMinor
        val budget = envelope.available.total.amountMinor + spentHere
        if (budget == 0L && spentHere == 0L) return@mapNotNull null
        val ratio = if (budget > 0) spentHere.toDouble() / budget else null
        EnvelopePace(
            categoryId = envelope.categoryId,
            budget = money(budget),
            spent = money(spentHere),
            spentRatio = ratio,
            elapsedRatio = elapsedRatio,
            status = when {
                ratio == null -> PaceStatus.NO_ALLOCATION
                spentHere == budget -> PaceStatus.PAID
                abs(ratio - elapsedRatio) <= PACE_EVEN_TOLERANCE -> PaceStatus.EVEN
                ratio > elapsedRatio -> PaceStatus.FASTER
                else -> PaceStatus.SLOWER
            },
            isWarning = ratio != null && ratio > PACE_WARNING_RATIO && spentHere != budget,
        )
    }

    return PaceReport(
        month = month,
        through = through,
        elapsedRatio = elapsedRatio,
        spent = money(spent),
        cumulative = cumulative.map { money(it) },
        base = base,
        baseMonthsUsed = baseData.monthsUsed,
        baseCumulative = baseData.cumulative.map { money(it) },
        baseThroughDay = baseThroughDay?.let { money(it) },
        baseDate = baseData.month?.takeIf { elapsedDays > 0 }?.let { baseMonth ->
            LocalDate(baseMonth.year, baseMonth.month, baseDay(elapsedDays, month, baseMonth, base))
        },
        delta = baseThroughDay?.let { delta(it, spent) },
        envelopes = envelopes,
        uncategorizedSpent = money(-(uncategorized?.activity?.total?.amountMinor ?: 0L)),
    )
}

/** The pace of one envelope; `null` while the budget has no start month or the month is before it. */
fun AnalyticsBook.envelopePace(
    categoryId: CategoryId,
    period: AnalyticsPeriod,
    base: PaceBase = PaceBase.PREVIOUS_MONTH,
): EnvelopePaceDetail? {
    val month = period.lastMonth
    val ledger = ledger(month) ?: return null
    val data = ledger.month(month) as? BudgetMonth.Active ?: return null
    val envelope = data.envelopes.firstOrNull { it.categoryId == categoryId }
    val spent = -(envelope?.activity?.total?.amountMinor ?: 0L)
    val budget = (envelope?.available?.total?.amountMinor ?: 0L) + spent
    val elapsedDays = elapsed(month)
    val baseData = paceBase(month, base, categoryId)
    return EnvelopePaceDetail(
        categoryId = categoryId,
        budget = money(budget),
        spent = money(spent),
        cumulative = dailyNet(month, categoryId).cumulativeUntil(elapsedDays).map { money(it) },
        baseCumulative = baseData.cumulative.map { money(it) },
        baseThroughDay = baseData.cumulative.getOrNull(elapsedDays - 1)?.let { money(it) },
        remaining = money(budget - spent),
        daysLeft = month.lastDay.day - elapsedDays,
    )
}
