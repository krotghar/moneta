package app.moneta.connector.analytics

import app.moneta.connector.tool.Args
import app.moneta.connector.tool.ToolError
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.PeriodClip
import app.moneta.core.analytics.baseThrough
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.yearAgo
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number
import kotlinx.datetime.yearMonth
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val EARLIEST = LocalDate(2000, 1, 1)

/** Период из `from` и `to`; по умолчанию текущий месяц, без `to` — по сегодня. */
internal fun period(args: Args, today: LocalDate): AnalyticsPeriod {
    val from = args.date("from")
    val to = args.date("to")
    if (from == null) {
        if (to != null) throw ToolError("Вместе с to нужен from")
        return AnalyticsPeriod.Month(today.yearMonth)
    }
    val end = to ?: today
    if (from > today) throw ToolError("Период ещё не начался: сегодня $today")
    if (from > end) throw ToolError("from позже to")
    if (from < EARLIEST) throw ToolError("from — не раньше $EARLIEST")
    if (end > LocalDate(today.year, 12, 31)) throw ToolError("to — не позже конца текущего года")
    return periodOf(from, end, today)
}

/**
 * Месяц, квартал или год, если даты — его начало и конец (или сегодня, когда он ещё идёт): от вида периода зависит,
 * с чем сравнивает приложение. «С 1-го по сегодня» — это месяц против прошлого месяца, а не против стольких же дней.
 */
internal fun periodOf(from: LocalDate, to: LocalDate, today: LocalDate): AnalyticsPeriod = listOf(
    AnalyticsPeriod.Month(from.yearMonth),
    AnalyticsPeriod.Quarter(from.year, (from.month.number + 2) / 3),
    AnalyticsPeriod.Year(from.year),
).firstOrNull { it.from == from && (it.to == to || to == today && today < it.to) } ?: AnalyticsPeriod.Custom(from, to)

internal fun PeriodClip.json(): JsonObject = buildJsonObject {
    put("from", period.from.toString())
    put("to", period.to.toString())
    if (isPartial) put("through", through.toString())
}

/** С чем сравнили: у неоконченного периода — на то же число. */
internal fun PeriodClip.baseJson(base: ComparisonBase): JsonObject = buildJsonObject {
    val periods = when (base) {
        ComparisonBase.PREVIOUS -> listOf(period.shift(-1))
        ComparisonBase.AVERAGE_3 -> listOf(period.shift(-3), period.shift(-1))
        ComparisonBase.YEAR_AGO -> listOf(period.yearAgo())
    }
    put("from", periods.first().from.toString())
    put("to", baseThrough(periods.last(), this@baseJson).toString())
    if (base == ComparisonBase.AVERAGE_3) put("average_of", 3)
}
