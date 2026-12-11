package app.moneta.core.designsystem.format

import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.lastDate
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** Russian texts of recurring rules: lists, badges and the rule form. */
object RecurrenceText {
    private const val LAST_DAY = 31

    /** `каждый день`, `раз в 30 дней`, `каждую неделю, ср и сб`, `каждый месяц, 10-го`, `каждый год, 10 декабря`. */
    fun describe(rule: RecurrenceRule): String = when (rule.unit) {
        PeriodUnit.DAY -> if (rule.step == 1) "каждый день" else "раз в ${rule.step} ${days(rule.step)}"
        PeriodUnit.WEEK -> {
            val head = if (rule.step == 1) "каждую неделю" else "раз в ${rule.step} ${weeks(rule.step)}"
            "$head, ${weekdayList(rule.effectiveWeekdays)}"
        }
        PeriodUnit.MONTH -> {
            val head = if (rule.step == 1) "каждый месяц" else "раз в ${rule.step} ${months(rule.step)}"
            val day = rule.effectiveMonthDay
            "$head, ${if (day == LAST_DAY) "в последний день" else "$day-го"}"
        }
        PeriodUnit.YEAR -> {
            val head = if (rule.step == 1) "каждый год" else "раз в ${rule.step} ${years(rule.step)}"
            "$head, ${RuDates.dayMonth(rule.startDate)}"
        }
    }

    /** `без окончания`, `до 10 июня 2027`, `12 платежей, последний 20 окт`. */
    fun ending(rule: RecurrenceRule): String {
        val endDate = rule.endDate
        val count = rule.count
        return when {
            endDate != null -> "до ${RuDates.dayMonth(endDate)} ${endDate.year}"
            count != null -> {
                val payments = "$count ${ruPlural(count, "платёж", "платежа", "платежей")}"
                val last = rule.lastDate()
                if (last == null) payments else "$payments, последний ${RuDates.dayMonthShort(last)}"
            }
            else -> "без окончания"
        }
    }

    /** The badge of a future row: `ежедневно`, `ср и сб`, `еженедельно`, `ежемесячно`, `ежегодно`, `раз в 3 дн.`. */
    fun frequencyBadge(rule: RecurrenceRule): String = when (rule.unit) {
        PeriodUnit.DAY -> if (rule.step == 1) "ежедневно" else "раз в ${rule.step} дн."
        PeriodUnit.WEEK -> when {
            rule.step > 1 -> "раз в ${rule.step} нед."
            rule.effectiveWeekdays.size > 1 -> weekdayList(rule.effectiveWeekdays)
            else -> "еженедельно"
        }
        PeriodUnit.MONTH -> if (rule.step == 1) "ежемесячно" else "раз в ${rule.step} мес."
        PeriodUnit.YEAR -> if (rule.step == 1) "ежегодно" else "раз в ${rule.step} г."
    }

    /** The badge of a row that waits for «Провести»: `сегодня`, `ждёт с 28 ноя` (as in «Регулярные»); a future date is `28 ноября`. */
    fun dueBadge(date: LocalDate, today: LocalDate): String = when {
        date == today -> "сегодня"
        date < today -> "ждёт с ${RuDates.dayMonthShort(date, today)}"
        else -> RuDates.dayMonth(date)
    }

    /** The second line of a rule in the list: `ждёт с 28 ноя`, `сегодня`, `завтра`, `5 дек`, `завершена`. */
    fun nextLabel(next: LocalDate?, today: LocalDate, finished: Boolean): String = when {
        finished -> "завершена"
        next == null -> ""
        next < today -> "ждёт с ${RuDates.dayMonthShort(next, today)}"
        next == today -> "сегодня"
        next == today.plus(DatePeriod(days = 1)) -> "завтра"
        else -> RuDates.dayMonthShort(next, today)
    }

    private fun weekdayList(days: Set<DayOfWeek>): String {
        val names = days.sortedBy { it.ordinal }.map(RuDates::weekdayShort)
        return if (names.size == 1) names.single() else names.dropLast(1).joinToString(", ") + " и " + names.last()
    }

    private fun days(n: Int) = ruPlural(n, "день", "дня", "дней")
    private fun weeks(n: Int) = ruPlural(n, "неделю", "недели", "недель")
    private fun months(n: Int) = ruPlural(n, "месяц", "месяца", "месяцев")
    private fun years(n: Int) = ruPlural(n, "год", "года", "лет")
}
