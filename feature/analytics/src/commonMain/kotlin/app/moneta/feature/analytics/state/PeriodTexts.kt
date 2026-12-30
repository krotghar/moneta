package app.moneta.feature.analytics.state

import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.designsystem.component.PeriodPick
import app.moneta.core.designsystem.format.RuDates
import kotlinx.datetime.LocalDate

private val quarterNames = listOf("I", "II", "III", "IV")

/** Label of the period chip: «Ноябрь 2026», «IV квартал 2026», «2026», «1 сен – 18 ноя 2026». */
fun AnalyticsPeriod.label(): String = when (this) {
    is AnalyticsPeriod.Month -> "${RuDates.title(month)}"
    is AnalyticsPeriod.Quarter -> "${quarterNames[quarter - 1]} квартал $year"
    is AnalyticsPeriod.Year -> "$year"
    is AnalyticsPeriod.Custom -> if (from.year == to.year) {
        "${RuDates.dayMonthShort(from)} – ${RuDates.dayMonthShort(to)} ${to.year}"
    } else {
        "${RuDates.dayMonthShort(from)} ${from.year} – ${RuDates.dayMonthShort(to)} ${to.year}"
    }
}

fun AnalyticsPeriod.toPick(): PeriodPick = when (this) {
    is AnalyticsPeriod.Month -> PeriodPick.Month(month)
    is AnalyticsPeriod.Quarter -> PeriodPick.Quarter(year, quarter)
    is AnalyticsPeriod.Year -> PeriodPick.Year(year)
    is AnalyticsPeriod.Custom -> PeriodPick.Range(from, to)
}

fun PeriodPick.toPeriod(): AnalyticsPeriod = when (this) {
    is PeriodPick.Month -> AnalyticsPeriod.Month(month)
    is PeriodPick.Quarter -> AnalyticsPeriod.Quarter(year, quarter)
    is PeriodPick.Year -> AnalyticsPeriod.Year(year)
    is PeriodPick.Range -> AnalyticsPeriod.Custom(from, to)
}

/** `›` leads only to a period that has begun: the domain does not count future periods. */
fun AnalyticsPeriod.canGoNext(today: LocalDate): Boolean = shift(1).from <= today

/** `‹` leads back while the earlier period still overlaps the history. */
fun AnalyticsPeriod.canGoPrevious(historyStart: LocalDate?): Boolean =
    historyStart != null && shift(-1).to >= historyStart

/** Years of the «Год» grid: from the first operation to today. */
fun AnalyticsBook.yearsWithData(): List<Int> {
    val first = historyStart?.year ?: today.year
    return (first..today.year).toList()
}
