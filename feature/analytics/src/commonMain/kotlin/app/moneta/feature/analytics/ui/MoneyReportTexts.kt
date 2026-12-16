package app.moneta.feature.analytics.ui

import app.moneta.core.analytics.report.PriceChange
import app.moneta.core.analytics.report.RecurrencePeriod
import app.moneta.core.analytics.report.RecurringPattern
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.analytics.state.RuMonths
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import kotlin.math.abs
import kotlin.math.roundToLong

internal fun monthsWord(n: Int): String = ruPlural(n, "месяц", "месяца", "месяцев")

/** «1,6 месяца», «2 месяца», «5 месяцев»: a fraction takes the genitive singular. */
internal fun reserveMonthsText(months: Double): String {
    val tenths = (months * 10).roundToLong()
    return if (tenths % 10 == 0L) {
        val whole = (tenths / 10).toInt()
        "${if (whole < 0) "$MINUS${-whole}" else whole} ${monthsWord(abs(whole))}"
    } else {
        "${oneDecimal(months)} месяца"
    }
}

/** «+0,1», «−0,3», «0,0». */
internal fun signedOneDecimal(value: Double): String {
    val text = oneDecimal(value)
    return if ((value * 10).roundToLong() > 0) "+$text" else text
}

/** «+0,1 за месяц · +0,7 за год»; `null` when neither change is known. */
internal fun reserveChangeText(changeMonth: Double?, changeYear: Double?): String? =
    listOfNotNull(
        changeMonth?.let { "${signedOneDecimal(it)} за месяц" },
        changeYear?.let { "${signedOneDecimal(it)} за год" },
    ).takeIf { it.isNotEmpty() }?.joinToString(" · ")

/** «34 дня». */
internal fun ageDaysText(days: Int): String = "$days ${ruPlural(days, "день", "дня", "дней")}"

/** «+5 дн. за месяц», «−3 дн. за месяц», «без изменений за месяц». */
internal fun ageChangeText(change: Int): String = when {
    change > 0 -> "+$change дн. за месяц"
    change < 0 -> "$MINUS${-change} дн. за месяц"
    else -> "без изменений за месяц"
}

/** The value of the «Возраст денег» line: «34 дн.»; `null` while there is no age yet. */
internal fun ageLineValue(days: Int?): String? = days?.let { "$it дн." }

/** «1 сумма не учтена — нет курса», «3 суммы не учтены…», «5 сумм не учтено…». */
internal fun missingRateText(count: Int): String {
    val words = ruPlural(count, "сумма не учтена", "суммы не учтены", "сумм не учтено")
    return "$count $words — нет курса"
}

/** «по 18-е». */
internal fun throughDayText(date: LocalDate): String = "по ${date.day}-е"

/** «Перерасход 3 месяца из 4», «Перерасход 3–4 месяца из 4». */
internal fun overspendingTitle(overspentMonths: List<Int>, shownMonths: Int): String {
    val min = overspentMonths.min()
    val max = overspentMonths.max()
    val count = if (min == max) "$min" else "$min–$max"
    return "Перерасход $count ${monthsWord(max)} из $shownMonths"
}

/** «июня» this year, «июня 2025» before. */
internal fun monthSinceText(date: LocalDate, today: LocalDate): String {
    val month = RuMonths.genitive(date.yearMonth)
    return if (date.year == today.year) month else "$month ${date.year}"
}

/** «5 ноября», «5 ноября 2025» before this year. */
internal fun dayText(date: LocalDate, today: LocalDate): String =
    if (date.year == today.year) RuMonths.day(date) else "${RuMonths.day(date)} ${date.year}"

private val monthsDative = listOf(
    "январю", "февралю", "марту", "апрелю", "маю", "июню", "июлю", "августу", "сентябрю", "октябрю", "ноябрю", "декабрю",
)

/** «к марту», «к марту 2027». */
internal fun byMonthText(month: YearMonth, today: LocalDate): String {
    val word = monthsDative[month.month.ordinal]
    return if (month.year == today.year) "к $word" else "к $word ${month.year}"
}

/** The net transfer line under «Сбережения»: label and amount; `null` without transfers. */
internal fun savingsTransfersLine(transfers: Money): Pair<String, String>? = when {
    transfers.amountMinor > 0 -> "из них переведено в накопления" to transfers.text()
    transfers.amountMinor < 0 -> "забрали из накоплений больше, чем отложили" to Money(-transfers.amountMinor, transfers.currency).text()
    else -> null
}

/** Display groups of the recurring screen; a pattern is in one group only, a price increase wins. */
internal enum class RecurringGroup(val title: String, val icon: String) {
    PriceUp("Подорожали", "trending_up"),
    NotRegular("Не заведены регулярными", "add_circle"),
    Regular("Уже регулярные", "event_repeat"),
}

internal fun RecurringPattern.group(): RecurringGroup = when {
    priceChange != null -> RecurringGroup.PriceUp
    !isRegular -> RecurringGroup.NotRegular
    else -> RecurringGroup.Regular
}

internal fun groupRecurring(patterns: List<RecurringPattern>): List<Pair<RecurringGroup, List<RecurringPattern>>> {
    val byGroup = patterns.groupBy { it.group() }
    return RecurringGroup.entries.mapNotNull { group -> byGroup[group]?.let { group to it } }
}

internal fun recurrenceText(period: RecurrencePeriod): String = when (period) {
    RecurrencePeriod.WEEK -> "каждую неделю"
    RecurrencePeriod.MONTH -> "каждый месяц"
    RecurrencePeriod.YEAR -> "каждый год"
}

/** «каждый месяц, около 5-го», «каждую неделю, по средам», «каждый год, около 12 марта». */
internal fun recurrenceDetailText(pattern: RecurringPattern): String = when (pattern.period) {
    RecurrencePeriod.WEEK -> {
        val day = DayOfWeek(pattern.typicalDay.coerceIn(1, 7))
        "каждую неделю, ${weekdayDative(day)}"
    }
    RecurrencePeriod.MONTH -> "каждый месяц, около ${pattern.typicalDay}-го"
    RecurrencePeriod.YEAR -> "каждый год, около ${RuMonths.day(pattern.lastDate)}"
}

/** «каждый месяц · 3,99 $» (after a price increase — the new price), «каждый месяц · ≈ 12 000 ֏» when the amount varies. */
internal fun recurrenceAmountText(pattern: RecurringPattern): String {
    val amount = if (pattern.priceChange != null) {
        formatAmount(pattern.lastAmount, AmountSign.None)
    } else if (pattern.amountVaries) {
        "≈ ${formatAmount(pattern.typicalAmount, AmountSign.None, wholeUnits = true)}"
    } else {
        formatAmount(pattern.typicalAmount, AmountSign.None)
    }
    return "${recurrenceText(pattern.period)} · $amount"
}

/**
 * Right side of a recurring row: the price change («3,49 → 3,99 $»; in the main currency «+10 000 с ноября»),
 * «сумма меняется», «с июня» for a pattern not yet made regular, or nothing.
 */
internal fun recurringNoteText(pattern: RecurringPattern, mainCurrency: CurrencyCode, today: LocalDate): String? {
    val change = pattern.priceChange
    return when {
        change != null -> priceChangeText(change, mainCurrency, today)
        pattern.amountVaries -> "сумма меняется"
        !pattern.isRegular -> "с ${monthSinceText(pattern.firstDate, today)}"
        else -> null
    }
}

internal fun priceChangeText(change: PriceChange, mainCurrency: CurrencyCode, today: LocalDate): String =
    if (change.current.currency == mainCurrency) {
        val diff = Money(change.current.amountMinor - change.previous.amountMinor, change.current.currency)
        "${diff.number(AmountSign.Explicit)} с ${monthSinceText(change.since, today)}"
    } else {
        "${change.previous.exactNumber()} → ${formatAmount(change.current, AmountSign.None)}"
    }

/** «Узнали по категории, получателю, сумме ±15 %, промежутку в месяц ±3 дня и комментарию. …» */
internal fun recurringHowText(period: RecurrencePeriod, hasComment: Boolean, hasPayee: Boolean): String {
    val gap = when (period) {
        RecurrencePeriod.WEEK -> "в неделю"
        RecurrencePeriod.MONTH -> "в месяц"
        RecurrencePeriod.YEAR -> "в год"
    }
    val signs = listOfNotNull(
        "категории",
        "получателю".takeIf { hasPayee },
        "сумме ±15\u00A0%",
        "промежутку $gap ±3\u00A0дня",
        "комментарию".takeIf { hasComment },
    )
    return "Узнали по ${signs.dropLast(1).joinToString(", ")} и ${signs.last()}. Операций сама аналитика не создаёт."
}

/** «Пока не видно повторов» explanation; [fullMonths] under three adds how short the history is. */
internal fun noRecurringText(fullMonths: Int): String {
    val base = "Платёж считается повторяющимся после трёх похожих раз: та же категория, близкая сумма и ровный промежуток."
    return when {
        fullMonths == 0 -> "$base Полных месяцев истории пока нет."
        fullMonths < 3 -> "$base Истории пока $fullMonths ${monthsWord(fullMonths)}."
        else -> base
    }
}

/** «35 %», «−12 %». */
internal fun percentNumberText(percent: Long): String = if (percent < 0) "$MINUS${-percent}\u00A0%" else "$percent\u00A0%"

/** Savings rate: «43 %», «−8 %». */
internal fun savingsRateText(ratio: Double): String = percentNumberText((ratio * 100).roundToLong())

/**
 * Y range of a line that does not start at zero, on whole [steps] (the smallest one giving at most three intervals
 * of data), so the chart's ticks land on round values; at least one step wide.
 */
internal fun roundChartRange(low: Long, high: Long, steps: List<Long>): LongRange {
    val step = steps.firstOrNull { high - low <= it * 3 } ?: steps.last()
    val from = low.floorDiv(step) * step
    val to = (high + step - 1).floorDiv(step) * step
    return from..maxOf(to, from + step)
}
