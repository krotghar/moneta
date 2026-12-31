package app.moneta.core.designsystem.format

import app.moneta.core.model.money.FixedDecimal
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlin.math.abs

private val monthsGenitive = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)
private val monthsShort = listOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")
private val monthsShortAlone = listOf("янв", "фев", "мар", "апр", "май", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")
private val monthsDative = listOf(
    "январю", "февралю", "марту", "апрелю", "маю", "июню", "июлю", "августу", "сентябрю", "октябрю", "ноябрю", "декабрю",
)
private val weekdaysShortNames = mapOf(
    DayOfWeek.MONDAY to "пн",
    DayOfWeek.TUESDAY to "вт",
    DayOfWeek.WEDNESDAY to "ср",
    DayOfWeek.THURSDAY to "чт",
    DayOfWeek.FRIDAY to "пт",
    DayOfWeek.SATURDAY to "сб",
    DayOfWeek.SUNDAY to "вс",
)
private val monthsNominative = listOf(
    "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
    "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь",
)
private val monthsPrepositional = listOf(
    "январе", "феврале", "марте", "апреле", "мае", "июне", "июле", "августе", "сентябре", "октябре", "ноябре", "декабре",
)
private val weekdays = mapOf(
    DayOfWeek.MONDAY to "понедельник",
    DayOfWeek.TUESDAY to "вторник",
    DayOfWeek.WEDNESDAY to "среда",
    DayOfWeek.THURSDAY to "четверг",
    DayOfWeek.FRIDAY to "пятница",
    DayOfWeek.SATURDAY to "суббота",
    DayOfWeek.SUNDAY to "воскресенье",
)

/** Russian month and date wording of every screen. */
object RuDates {

    /** `Сегодня, 30 ноября`, `Вчера, 29 ноября`, `28 ноября, пятница`, `28 ноября 2025, пятница` (other year). */
    fun dayHeader(date: LocalDate, today: LocalDate): String {
        val day = "${date.day} ${monthsGenitive[date.month.ordinal]}"
        return when {
            date == today -> "Сегодня, $day"
            date == today.minus(DatePeriod(days = 1)) -> "Вчера, $day"
            date.year != today.year -> "$day ${date.year}, ${weekdays.getValue(date.dayOfWeek)}"
            else -> "$day, ${weekdays.getValue(date.dayOfWeek)}"
        }
    }

    /** `сегодня`, `вчера`, `3 ноя`, `3 ноя 2025` (other year). */
    fun shortDate(date: LocalDate, today: LocalDate): String = when {
        date == today -> "сегодня"
        date == today.minus(DatePeriod(days = 1)) -> "вчера"
        else -> shortDay(date, today)
    }

    /** `Сегодня`, `Вчера`, `28 ноя`, `28 ноя 2025` (other year). */
    fun dateChip(date: LocalDate, today: LocalDate): String = when {
        date == today -> "Сегодня"
        date == today.minus(DatePeriod(days = 1)) -> "Вчера"
        else -> shortDay(date, today)
    }

    /** `Ноябрь`, `Ноябрь 2025` (other year). */
    fun monthName(month: YearMonth, currentYear: Int): String {
        val name = monthsNominative[month.month.ordinal]
        return if (month.year == currentYear) name else "$name ${month.year}"
    }

    /** `в ноябре`, `в ноябре 2025` (other year). */
    fun inMonth(month: YearMonth, currentYear: Int): String {
        val name = "в ${monthsPrepositional[month.month.ordinal]}"
        return if (month.year == currentYear) name else "$name ${month.year}"
    }

    /** `28 ноября` — without the weekday and the year. */
    fun dayMonth(date: LocalDate): String = "${date.day} ${monthsGenitive[date.month.ordinal]}"

    /** `ср`. */
    fun weekdayShort(day: DayOfWeek): String = weekdaysShortNames.getValue(day)

    /** `пн`…`вс`. */
    val weekdaysShort: List<String> = DayOfWeek.entries.map { weekdaysShortNames.getValue(it) }

    /** `понедельник`. */
    fun weekdayName(day: DayOfWeek): String = weekdays.getValue(day)

    /** `ноябрь`. */
    fun nominative(month: YearMonth): String = monthsNominative[month.month.ordinal].lowercase()

    /** `ноября`. */
    fun genitive(month: YearMonth): String = monthsGenitive[month.month.ordinal]

    /** `ноябрю`. */
    fun dative(month: YearMonth): String = monthsDative[month.month.ordinal]

    /** `ноябре`. */
    fun prepositional(month: YearMonth): String = monthsPrepositional[month.month.ordinal]

    /** `май`, `дек` — a month without a day. */
    fun monthShort(month: YearMonth): String = monthsShortAlone[month.month.ordinal]

    /** `Ноябрь 2026`. */
    fun title(month: YearMonth): String = "${monthsNominative[month.month.ordinal]} ${month.year}"

    /** `Декабрь`, `дек 2025` (other year). */
    fun monthCompact(month: YearMonth, currentYear: Int): String =
        if (month.year == currentYear) monthsNominative[month.month.ordinal] else "${monthShort(month)} ${month.year}"

    /** `май – октябрь`, `дек 2025 – ноя 2026` across years. */
    fun range(from: YearMonth, to: YearMonth): String = if (from.year == to.year) {
        "${nominative(from)} – ${nominative(to)}"
    } else {
        "${monthShort(from)} ${from.year} – ${monthShort(to)} ${to.year}"
    }

    /** `30 ноября`, `30 ноября 2025` (other year). */
    fun dayMonthLong(date: LocalDate, today: LocalDate): String =
        if (date.year == today.year) dayMonth(date) else dayMonthYear(date)

    /** `30 ноября 2025`. */
    fun dayMonthYear(date: LocalDate): String = "${dayMonth(date)} ${date.year}"

    /** `18 ноября, среда`, `18 ноября 2025, вторник` (other year). */
    fun dayFull(date: LocalDate, today: LocalDate): String = "${dayMonthLong(date, today)}, ${weekdayName(date.dayOfWeek)}"

    /** `10 декабря, чт`; with [today] given also `10 декабря 2025, ср` for another year. */
    fun dayWithWeekday(date: LocalDate, today: LocalDate? = null): String =
        "${if (today == null) dayMonth(date) else dayMonthLong(date, today)}, ${weekdaysShortNames.getValue(date.dayOfWeek)}"

    /** `5 дек`; with [today] given also `5 дек 2027` for another year. */
    fun dayMonthShort(date: LocalDate, today: LocalDate? = null): String =
        if (today == null) "${date.day} ${monthsShort[date.month.ordinal]}" else shortDay(date, today)

    /** `26 декабря, 14:15`, `26 декабря 2025, 14:15` (other year). */
    fun dayTime(moment: LocalDateTime, today: LocalDate): String {
        val year = if (moment.year == today.year) "" else " ${moment.year}"
        return "${dayMonth(moment.date)}$year, ${moment.hour.toString().padStart(2, '0')}:${moment.minute.toString().padStart(2, '0')}"
    }

    private fun shortDay(date: LocalDate, today: LocalDate): String {
        val day = "${date.day} ${monthsShort[date.month.ordinal]}"
        return if (date.year == today.year) day else "$day ${date.year}"
    }
}

/** Russian plural form for [n]: `ruPlural(2, "операция", "операции", "операций")` → `операции`. */
fun ruPlural(n: Int, one: String, few: String, many: String): String {
    val magnitude = abs(n)
    val lastTwo = magnitude % 100
    val last = magnitude % 10
    return when {
        lastTwo in 11..14 -> many
        last == 1 -> one
        last in 2..4 -> few
        else -> many
    }
}

/** «2 операции». */
fun ruCount(n: Int, one: String, few: String, many: String): String = "$n ${ruPlural(n, one, few, many)}"

/** Exchange rate with [decimals] places, comma as separator, thousands by six-per-em space (U+2006 + U+2060): `387,50`. */
fun formatRate(rate: FixedDecimal, decimals: Int = 2): String {
    require(decimals in 0..FixedDecimal.SCALE) { "decimals out of range: $decimals" }
    val dropped = pow10(FixedDecimal.SCALE - decimals)
    val magnitude = (abs(rate.scaled) + dropped / 2) / dropped
    val unit = pow10(decimals)
    val whole = groupThousands((magnitude / unit).toString())
    val fraction = if (decimals == 0) "" else "," + (magnitude % unit).toString().padStart(decimals, '0')
    val sign = if (rate.scaled < 0 && magnitude != 0L) MINUS.toString() else ""
    return sign + whole + fraction
}

private fun pow10(power: Int): Long {
    var result = 1L
    repeat(power) { result *= 10 }
    return result
}
