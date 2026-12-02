package app.moneytracker.feature.analytics.state

import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.designsystem.component.PeriodPick
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

private val monthsNominative = listOf(
    "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь", "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь",
)
private val monthsGenitive = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря",
)
private val monthsShort = listOf("янв", "фев", "мар", "апр", "май", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")
private val monthsPrepositional = listOf(
    "январе", "феврале", "марте", "апреле", "мае", "июне", "июле", "августе", "сентябре", "октябре", "ноябре", "декабре",
)
private val quarterNames = listOf("I", "II", "III", "IV")

/** Russian month words of the reports. */
object RuMonths {
    /** «Ноябрь». */
    fun nominative(month: YearMonth): String = monthsNominative[month.month.ordinal]

    /** «ноябрь». */
    fun lowerNominative(month: YearMonth): String = nominative(month).lowercase()

    /** «ноября». */
    fun genitive(month: YearMonth): String = monthsGenitive[month.month.ordinal]

    /** «ноя». */
    fun short(month: YearMonth): String = monthsShort[month.month.ordinal]

    /** «в ноябре» without «в»: «ноябре». */
    fun prepositional(month: YearMonth): String = monthsPrepositional[month.month.ordinal]

    /** «18 ноября». */
    fun day(date: LocalDate): String = "${date.day} ${monthsGenitive[date.month.ordinal]}"

    /** «18 ноя». */
    fun shortDay(date: LocalDate): String = "${date.day} ${monthsShort[date.month.ordinal]}"

    /** «май – октябрь», «дек 2025 – ноя 2026» across years. */
    fun range(from: YearMonth, to: YearMonth): String = if (from.year == to.year) {
        "${lowerNominative(from)} – ${lowerNominative(to)}"
    } else {
        "${short(from)} ${from.year} – ${short(to)} ${to.year}"
    }
}

/** Label of the period chip: «Ноябрь 2026», «IV квартал 2026», «2026», «1 сен – 18 ноя 2026». */
fun AnalyticsPeriod.label(): String = when (this) {
    is AnalyticsPeriod.Month -> "${RuMonths.nominative(month)} ${month.year}"
    is AnalyticsPeriod.Quarter -> "${quarterNames[quarter - 1]} квартал $year"
    is AnalyticsPeriod.Year -> "$year"
    is AnalyticsPeriod.Custom -> if (from.year == to.year) {
        "${RuMonths.shortDay(from)} – ${RuMonths.shortDay(to)} ${to.year}"
    } else {
        "${RuMonths.shortDay(from)} ${from.year} – ${RuMonths.shortDay(to)} ${to.year}"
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
