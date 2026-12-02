package app.moneytracker.feature.analytics.ui

import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.PeriodClip
import app.moneytracker.core.analytics.report.COMPARE_THRESHOLD_UNITS
import app.moneytracker.core.analytics.report.ComparisonBase
import app.moneytracker.core.analytics.report.TREND_MIN_AVERAGE_UNITS
import app.moneytracker.core.analytics.yearAgo
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.ruPlural
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.CurrencyMinorUnits
import app.moneytracker.core.model.money.Money
import app.moneytracker.feature.analytics.state.RuMonths
import app.moneytracker.feature.analytics.state.label
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import kotlin.math.abs

private val weekdayNames = mapOf(
    DayOfWeek.MONDAY to "понедельник",
    DayOfWeek.TUESDAY to "вторник",
    DayOfWeek.WEDNESDAY to "среда",
    DayOfWeek.THURSDAY to "четверг",
    DayOfWeek.FRIDAY to "пятница",
    DayOfWeek.SATURDAY to "суббота",
    DayOfWeek.SUNDAY to "воскресенье",
)

/** «18 ноября, среда»; another year — «18 ноября 2025, вторник». */
internal fun dayTitle(date: LocalDate, today: LocalDate): String {
    val day = if (date.year == today.year) RuMonths.day(date) else "${RuMonths.day(date)} ${date.year}"
    return "$day, ${weekdayNames.getValue(date.dayOfWeek)}"
}

/** The verdict of «Чаще или дороже»: the bold head and the rest of the sentence. */
internal data class WhyVerdict(val head: String, val text: String)

/**
 * The words for how [frequencyEffect] (more or fewer operations at the usual ticket) and [ticketEffect] (the ticket
 * itself) made up the change; [extraCount] — operations now minus usually, rounded. An effect under one unit is none.
 */
internal fun whyVerdict(frequencyEffect: Money, ticketEffect: Money, extraCount: Int): WhyVerdict {
    val f = frequencyEffect.whole().signum()
    val t = ticketEffect.whole().signum()
    val head = when {
        f > 0 && t > 0 -> "Чаще и дороже:"
        f > 0 -> "Чаще, а не дороже:"
        t > 0 -> "Дороже, а не чаще:"
        f < 0 && t < 0 -> "Реже и дешевле:"
        f < 0 -> "Реже:"
        t < 0 -> "Дешевле:"
        else -> "Как обычно:"
    }
    val parts = buildList {
        val count = abs(extraCount)
        val times = ruPlural(count, "раз", "раза", "раз")
        when {
            f > 0 && count == 1 -> add("лишний раз дал ≈ ${frequencyEffect.text(AmountSign.Plus)}")
            f > 0 && count > 0 -> add("лишние $count $times дали ≈ ${frequencyEffect.text(AmountSign.Plus)}")
            f > 0 -> add("операций чуть больше — ≈ ${frequencyEffect.text(AmountSign.Plus)}")
            f < 0 && count > 0 -> add("на $count ${ruPlural(count, "операцию", "операции", "операций")} меньше — ≈ ${frequencyEffect.abs().text(AmountSign.Minus)}")
            f < 0 -> add("операций чуть меньше — ≈ ${frequencyEffect.abs().text(AmountSign.Minus)}")
        }
        when {
            t > 0 -> add("чек стал больше — ≈ ${ticketEffect.text(AmountSign.Plus)}")
            t < 0 -> add("чек стал меньше на ≈ ${ticketEffect.abs().text()}")
        }
    }
    val text = if (parts.isEmpty()) "ни частота, ни чек заметно не изменились." else parts.joinToString(", ") + "."
    return WhyVerdict(head, text)
}

private fun Long.signum(): Int = if (this > 0) 1 else if (this < 0) -1 else 0

private fun Money.abs(): Money = Money(abs(amountMinor), currency)

/** «Ноябрь по 18-е» for an unfinished month, otherwise the period label: «Ноябрь 2026», «IV квартал 2026». */
internal fun currentLabel(clip: PeriodClip): String {
    val period = clip.period
    return if (period is AnalyticsPeriod.Month && clip.isPartial) {
        "${RuMonths.nominative(period.month)} по ${clip.through.day}-е"
    } else {
        period.label()
    }
}

/** The months of an «среднее 3 мес.» base: «август – октябрь»; [short] — «авг – окт». */
internal fun averageMonths(period: AnalyticsPeriod, short: Boolean = false): String? {
    val month = (period as? AnalyticsPeriod.Month)?.month ?: return null
    val first = minusMonths(month, 3)
    val last = minusMonths(month, 1)
    return if (short) {
        if (first.year == last.year) "${RuMonths.short(first)} – ${RuMonths.short(last)}"
        else "${RuMonths.short(first)} ${first.year} – ${RuMonths.short(last)} ${last.year}"
    } else {
        RuMonths.range(first, last)
    }
}

private fun minusMonths(month: YearMonth, count: Int): YearMonth {
    val index = month.year * 12 + month.month.ordinal - count
    return YearMonth(index.floorDiv(12), index.mod(12) + 1)
}

/**
 * What the base sum stands for, under it: «Обычно к 18-му», «К 18 октября», «К 18 ноября 2025»; for an ended month —
 * «Обычно», «Октябрь», «Ноябрь 2025»; other periods — «Обычно», «Прошлый период», «Год назад».
 */
internal fun baseLabel(base: ComparisonBase, clip: PeriodClip): String {
    val month = (clip.period as? AnalyticsPeriod.Month)?.month
    val day = clip.through.day
    return when (base) {
        ComparisonBase.AVERAGE_3 -> if (month != null && clip.isPartial) "Обычно к $day-му" else "Обычно"
        ComparisonBase.PREVIOUS -> when {
            month == null -> "Прошлый ${clip.period.noun().nominative}"
            else -> {
                val previous = minusMonths(month, 1)
                if (clip.isPartial) "К ${sameDay(previous, day)} ${RuMonths.genitive(previous)}" else RuMonths.nominative(previous)
            }
        }
        ComparisonBase.YEAR_AGO -> when {
            month == null -> "Год назад"
            else -> {
                val ago = (clip.period.yearAgo() as AnalyticsPeriod.Month).month
                if (clip.isPartial) {
                    "К ${sameDay(ago, day)} ${RuMonths.genitive(ago)} ${ago.year}"
                } else {
                    "${RuMonths.nominative(ago)} ${ago.year}"
                }
            }
        }
    }
}

/** The same ordinal day in a shorter month is its last day, as the domain compares. */
private fun sameDay(month: YearMonth, day: Int): Int = minOf(day, month.lastDay.day)

/**
 * The verdict line of «Сравнение с обычным»: «На 19 200 ֏ больше обычного (+6 %)», «На 26 500 ֏ больше, чем в
 * октябре (+8 %)», «…, чем год назад»; no difference — «Как обычно» / «Столько же, сколько в октябре».
 */
internal fun compareHeadline(diff: Money, ratio: Double?, base: ComparisonBase, period: AnalyticsPeriod): String {
    val previousMonth = (period as? AnalyticsPeriod.Month)?.month?.let { minusMonths(it, 1) }
    val whom = when (base) {
        ComparisonBase.AVERAGE_3 -> null
        ComparisonBase.PREVIOUS -> previousMonth?.let { "в ${RuMonths.prepositional(it)}" } ?: "в прошлом ${period.noun().prepositional}"
        ComparisonBase.YEAR_AGO -> "год назад"
    }
    val whole = diff.whole()
    if (whole == 0L) return if (whom == null) "Как обычно" else "Столько же, сколько $whom"
    val more = if (whole > 0) "больше" else "меньше"
    val amount = diff.abs().text()
    val percent = ratio?.let { " (${signedPercentText(it)})" }.orEmpty()
    return if (whom == null) "На $amount $more обычного$percent" else "На $amount $more, чем $whom$percent"
}

/** The note under the comparison: what «обычно» is and the threshold. */
internal fun compareFootnote(base: ComparisonBase, clip: PeriodClip, threshold: Money): String {
    val month = (clip.period as? AnalyticsPeriod.Month)?.month
    val hidden = "Категории, где разница меньше ${threshold.text()}, не показаны."
    val what = when (base) {
        ComparisonBase.AVERAGE_3 -> {
            val months = averageMonths(clip.period)
            when {
                months == null -> "«Обычно» — среднее трёх прошлых периодов."
                clip.isPartial -> "«Обычно» — среднее за $months на то же число месяца."
                else -> "«Обычно» — среднее за $months."
            }
        }
        ComparisonBase.PREVIOUS -> when {
            month == null -> "Сравниваем с прошлым периодом такой же длины."
            clip.isPartial -> {
                val previous = minusMonths(month, 1)
                "Сравниваем на то же число: 1–${clip.through.day} ${RuMonths.genitive(month)} против " +
                    "1–${sameDay(previous, clip.through.day)} ${RuMonths.genitive(previous)}."
            }
            else -> "Сравниваем ${RuMonths.lowerNominative(month)} с ${RuMonths.instrumental(minusMonths(month, 1))}."
        }
        ComparisonBase.YEAR_AGO -> when {
            month == null -> "Год назад — тот же период прошлого года."
            clip.isPartial -> "Год назад — те же числа прошлого года: 1–${clip.through.day} ${RuMonths.genitive(month)} ${month.year - 1}."
            else -> "Год назад — ${RuMonths.lowerNominative(month)} ${month.year - 1}."
        }
    }
    return "$what $hidden"
}

private val monthsInstrumental = listOf(
    "январём", "февралём", "мартом", "апрелем", "маем", "июнем", "июлем", "августом", "сентябрём", "октябрём", "ноябрём",
    "декабрём",
)

private fun RuMonths.instrumental(month: YearMonth): String = monthsInstrumental[month.month.ordinal]

/** The threshold of the comparison lists in the main currency. */
internal fun compareThreshold(currency: CurrencyCode): Money =
    Money(COMPARE_THRESHOLD_UNITS * unitMinor(currency), currency)

/** The smallest monthly average the trends show, in the main currency. */
internal fun trendThreshold(currency: CurrencyCode): Money =
    Money(TREND_MIN_AVERAGE_UNITS * unitMinor(currency), currency)

internal class PeriodNoun(val nominative: String, val prepositional: String, val dative: String)

/** «месяц / месяце / месяцу», «квартал…», «год…», a custom range — «период…». */
internal fun AnalyticsPeriod.noun(): PeriodNoun = when (this) {
    is AnalyticsPeriod.Month -> PeriodNoun("месяц", "месяце", "месяцу")
    is AnalyticsPeriod.Quarter -> PeriodNoun("квартал", "квартале", "кварталу")
    is AnalyticsPeriod.Year -> PeriodNoun("год", "году", "году")
    is AnalyticsPeriod.Custom -> PeriodNoun("период", "периоде", "периоду")
}

/** After the difference in «Почему выросло»: «к обычному», «к прошлому месяцу», «за год». */
internal fun whyDeltaSuffix(base: ComparisonBase, period: AnalyticsPeriod): String = when (base) {
    ComparisonBase.AVERAGE_3 -> "к обычному"
    ComparisonBase.PREVIOUS -> "к прошлому ${period.noun().dative}"
    ComparisonBase.YEAR_AGO -> "за год"
}

private fun unitMinor(currency: CurrencyCode): Long {
    var unit = 1L
    repeat(CurrencyMinorUnits.of(currency)) { unit *= 10 }
    return unit
}

/** Why the base is missing: the title and the text of the empty state. */
internal fun noBaseTexts(base: ComparisonBase, historyStart: LocalDate?, fullMonths: Int): Pair<String, String> = when (base) {
    ComparisonBase.YEAR_AGO -> {
        val since = historyStart?.let { "История начинается с ${RuMonths.genitive(it.yearMonth)} ${it.year}. " }.orEmpty()
        "Год назад записей нет" to "${since}Сравните с прошлым месяцем."
    }
    ComparisonBase.AVERAGE_3 -> "Для среднего нужно 3 полных месяца" to
        "Сейчас полных месяцев $fullMonths. Пока сравните с прошлым месяцем."
    ComparisonBase.PREVIOUS -> "Прошлого периода в истории нет" to
        "Сравнение появится, когда закончится первый месяц с операциями."
}

/**
 * A heat-map cell in thousands, as the canvas writes it: «4,3», «15,8»; from 100 000 — «254к». `null` — nothing spent.
 */
internal fun heatDayLabel(whole: Long): String? {
    if (whole <= 0) return null
    if (whole >= 100_000) return "${(whole + 500) / 1000}к"
    val tenths = maxOf(1L, (whole + 50) / 100)
    return "${tenths / 10},${tenths % 10}"
}

/** «2 расхода · Продукты, Кафе»; more than three categories — «Продукты, Кафе, Такси и ещё 2». */
internal fun dayCardSubtitle(expenses: Int, categories: List<String>): String {
    val count = "$expenses ${ruPlural(expenses, "расход", "расхода", "расходов")}"
    if (categories.isEmpty()) return count
    val shown = categories.take(3).joinToString(", ")
    val rest = categories.size - 3
    return if (rest > 0) "$count · $shown и ещё $rest" else "$count · $shown"
}

/** Percent of a part, «64 %», for the top summary; `null` when the whole is nothing. */
internal fun shareText(part: Money, whole: Money): String? =
    if (whole.amountMinor <= 0) null else percentText(part.amountMinor.toDouble() / whole.amountMinor)

/** «3 раза». */
internal fun timesText(count: Int): String = "$count ${ruPlural(count, "раз", "раза", "раз")}"
