package app.moneta.core.model.recurring

import app.moneta.core.model.common.PeriodUnit
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth

/** Dates of the rule inside `[from, to]`, ascending, honouring start, end date and count. */
fun RecurrenceRule.dates(from: LocalDate, to: LocalDate): List<LocalDate> {
    val result = mutableListOf<LocalDate>()
    forEachDate { date ->
        if (date > to) return@forEachDate false
        if (date >= from) result += date
        true
    }
    return result
}

/** The first [n] dates of the rule not before [from]. */
fun RecurrenceRule.firstDates(from: LocalDate, n: Int): List<LocalDate> {
    val result = mutableListOf<LocalDate>()
    if (n <= 0) return result
    forEachDate { date ->
        if (date >= from) result += date
        result.size < n
    }
    return result
}

/** The last date of the rule, `null` while it is endless. */
fun RecurrenceRule.lastDate(): LocalDate? = when {
    endDate != null -> dates(startDate, endDate).lastOrNull()
    count != null -> {
        var last: LocalDate? = null
        forEachDate { date ->
            last = date
            true
        }
        last
    }
    else -> null
}

/**
 * Walks the dates in ascending order from [startDate] period by period (a period is bounded, so an endless rule
 * does not loop over dates) until [visit] returns `false`, the end date passes or [count] is reached.
 */
private inline fun RecurrenceRule.forEachDate(visit: (LocalDate) -> Boolean) {
    var emitted = 0
    var period = 0L
    while (true) {
        val dates = periodDates(period)
        for (date in dates) {
            if (date < startDate) continue
            if (endDate != null && date > endDate) return
            if (count != null && emitted >= count) return
            emitted++
            if (!visit(date)) return
        }
        if (count != null && emitted >= count) return
        period++
    }
}

private fun mondayOf(date: LocalDate): LocalDate = date.plus(-(date.dayOfWeek.isoDayNumber - 1), DateTimeUnit.DAY)

private fun RecurrenceRule.periodDates(period: Long): List<LocalDate> = when (unit) {
    PeriodUnit.DAY -> listOf(startDate.plus(period * step, DateTimeUnit.DAY))
    PeriodUnit.WEEK -> {
        val monday = mondayOf(startDate).plus(period * step * 7, DateTimeUnit.DAY)
        effectiveWeekdays.map { it.isoDayNumber }.sorted().map { monday.plus(it - 1, DateTimeUnit.DAY) }
    }
    PeriodUnit.MONTH -> {
        val month = startDate.yearMonth.firstDay.plus(period * step, DateTimeUnit.MONTH).yearMonth
        listOf(LocalDate(month.year, month.month, minOf(effectiveMonthDay, month.lastDay.day)))
    }
    PeriodUnit.YEAR -> {
        val year = startDate.year + (period * step).toInt()
        val lastDay = LocalDate(year, startDate.month, 1).yearMonth.lastDay.day
        listOf(LocalDate(year, startDate.month, minOf(startDate.day, lastDay)))
    }
}
