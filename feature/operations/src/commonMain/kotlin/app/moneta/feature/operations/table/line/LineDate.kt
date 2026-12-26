package app.moneta.feature.operations.table.line

import kotlin.math.abs
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.number

internal object LineDate {
    private val typed = Regex("""(\d{1,2})[./, ](\d{1,2})(?:[./, ](\d{2}|20\d{2}))?""")

    private const val HALF_YEAR_DAYS = 184
    private const val CENTURY = 2000

    /** Without a year — the nearest to [today], half a year away at most; `null` — not a date. */
    fun parse(text: String, today: LocalDate): LocalDate? {
        val (day, month, year) = typed.matchEntire(text.trim())?.destructured ?: return null
        fun of(year: Int): LocalDate? = try {
            LocalDate(year, month.toInt(), day.toInt())
        } catch (_: IllegalArgumentException) {
            null
        }
        if (year.isNotEmpty()) return of(year.toInt().let { if (year.length == 2) CENTURY + it else it })
        return (today.year - 1..today.year + 1).mapNotNull(::of)
            .minByOrNull { abs(today.daysUntil(it)) }
            ?.takeIf { abs(today.daysUntil(it)) <= HALF_YEAR_DAYS }
    }

    /** With the year when it is not the current one, or without it the text would be read as another date. */
    fun text(date: LocalDate, today: LocalDate): String {
        val short = "${date.day.twoDigits()}.${date.month.number.twoDigits()}"
        if (date.year == today.year && parse(short, today) == date) return short
        val year = if (date.year in CENTURY until CENTURY + 100) (date.year - CENTURY).twoDigits() else date.year.toString()
        return "$short.$year"
    }

    private fun Int.twoDigits(): String = toString().padStart(2, '0')
}
