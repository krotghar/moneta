package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.FlowType
import app.moneytracker.core.analytics.PeriodClip
import app.moneytracker.core.analytics.clip
import app.moneytracker.core.model.money.Money
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth

enum class HeatLevel { NONE, L1, L2, L3, L4, MAX }

/** [amount] is the net expense of the day; a day with nothing spent (or less than nothing) is [HeatLevel.NONE]. */
data class CalendarDay(val date: LocalDate, val amount: Money, val level: HeatLevel, val isFuture: Boolean)

/** [thresholds] — the three quartile borders of the non-zero days; [max] — the biggest day. */
data class CalendarMonth(val month: YearMonth, val days: List<CalendarDay>, val thresholds: List<Money>, val max: Money)

/** The months share the borders of the whole year. */
data class CalendarYear(val year: Int, val months: List<CalendarMonth>)

/** [average] — spending without recurring operations / number of such weekdays in the period (days without spending count). */
data class WeekdayAverage(val dayOfWeek: DayOfWeek, val average: Money, val isMax: Boolean)

data class WeekdayReport(val clip: PeriodClip, val days: List<WeekdayAverage>)

private class Scale(val q1: Long, val q2: Long, val q3: Long, val max: Long)

/** Quartiles by nearest rank: the value at rank ceil(p * n). */
private fun scaleOf(amounts: List<Long>): Scale {
    val sorted = amounts.filter { it > 0 }.sorted()
    if (sorted.isEmpty()) return Scale(0, 0, 0, 0)
    fun at(percent: Int) = sorted[(maxOf(1, (percent * sorted.size + 99) / 100)) - 1]
    return Scale(at(25), at(50), at(75), sorted.last())
}

private fun levelOf(amount: Long, scale: Scale): HeatLevel = when {
    amount <= 0 -> HeatLevel.NONE
    amount == scale.max -> HeatLevel.MAX
    amount <= scale.q1 -> HeatLevel.L1
    amount <= scale.q2 -> HeatLevel.L2
    amount <= scale.q3 -> HeatLevel.L3
    else -> HeatLevel.L4
}

private fun AnalyticsBook.dailyOf(month: YearMonth): LongArray =
    byMonth[month]?.dailyExpense ?: LongArray(month.lastDay.day)

private fun AnalyticsBook.monthWith(month: YearMonth, scale: Scale): CalendarMonth {
    val daily = dailyOf(month)
    val days = daily.indices.map { index ->
        val date = LocalDate(month.year, month.month, index + 1)
        CalendarDay(date, money(daily[index]), levelOf(daily[index], scale), date > today)
    }
    return CalendarMonth(month, days, listOf(money(scale.q1), money(scale.q2), money(scale.q3)), money(scale.max))
}

fun AnalyticsBook.calendarMonth(month: YearMonth): CalendarMonth = monthWith(month, scaleOf(dailyOf(month).toList()))

fun AnalyticsBook.calendarYear(year: Int): CalendarYear {
    val months = monthRange(YearMonth(year, 1), YearMonth(year, 12))
    val scale = scaleOf(months.flatMap { dailyOf(it).toList() })
    return CalendarYear(year, months.map { monthWith(it, scale) })
}

fun AnalyticsBook.weekdays(period: AnalyticsPeriod): WeekdayReport {
    val clip = period.clip(today)
    val sums = LongArray(7)
    val counts = IntArray(7)
    var date = period.from
    while (date <= clip.through) {
        counts[date.dayOfWeek.ordinal]++
        date = date.plus(1, DateTimeUnit.DAY)
    }
    for (month in monthRange(period.from.yearMonth, clip.through.yearMonth)) {
        for (flow in byMonth[month]?.flows.orEmpty()) {
            if (flow.type != FlowType.EXPENSE || flow.recurring != null) continue
            if (flow.date < period.from || flow.date > clip.through) continue
            sums[flow.date.dayOfWeek.ordinal] += flow.amount.amountMinor
        }
    }
    val averages = DayOfWeek.entries.map { day ->
        val count = counts[day.ordinal]
        if (count == 0) 0L else roundDiv(sums[day.ordinal], count)
    }
    val max = averages.max()
    return WeekdayReport(clip, DayOfWeek.entries.mapIndexed { index, day ->
        WeekdayAverage(day, money(averages[index]), max > 0 && averages[index] == max)
    })
}
