package app.moneytracker.core.designsystem.component

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus

internal enum class QuickRange(val label: String) {
    Last30Days("Последние 30 дней"),
    Last90Days("90 дней"),
    YearToDate("С начала года"),
    Last12Months("12 месяцев"),
}

internal fun quickRange(range: QuickRange, today: LocalDate): PeriodPick.Range = when (range) {
    QuickRange.Last30Days -> PeriodPick.Range(today.minus(DatePeriod(days = 29)), today)
    QuickRange.Last90Days -> PeriodPick.Range(today.minus(DatePeriod(days = 89)), today)
    QuickRange.YearToDate -> PeriodPick.Range(LocalDate(today.year, 1, 1), today)
    QuickRange.Last12Months -> PeriodPick.Range(today.minus(DatePeriod(years = 1)).plus(DatePeriod(days = 1)), today)
}

internal fun isMonthEnabled(month: YearMonth, today: LocalDate): Boolean =
    month <= YearMonth(today.year, today.month)

internal fun isQuarterEnabled(year: Int, quarter: Int, today: LocalDate): Boolean =
    year < today.year || (year == today.year && quarter <= quarterOf(today))

internal fun quarterOf(date: LocalDate): Int = (date.month.number - 1) / 3 + 1

/** New «С» of a range: not after [today]; «По» moves up to it when it would end before. */
internal fun rangeWithFrom(range: PeriodPick.Range, from: LocalDate, today: LocalDate): PeriodPick.Range {
    val start = minOf(from, today)
    return PeriodPick.Range(start, maxOf(range.to, start))
}

/** New «По» of a range: not after [today]; «С» moves down to it when it would start after. */
internal fun rangeWithTo(range: PeriodPick.Range, to: LocalDate, today: LocalDate): PeriodPick.Range {
    val end = minOf(to, today)
    return PeriodPick.Range(minOf(range.from, end), end)
}

private val monthsGenitive = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)

internal fun fullDate(date: LocalDate): String = "${date.day} ${monthsGenitive[date.month.ordinal]} ${date.year}"
