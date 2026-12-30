package app.moneta.feature.analytics.ui

import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.PeriodClip
import app.moneta.core.analytics.baseThrough
import app.moneta.core.analytics.yearAgo
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.report.Delta
import app.moneta.core.analytics.report.EnvelopePace
import app.moneta.core.analytics.report.PaceBase
import app.moneta.core.analytics.report.PaceReport
import app.moneta.core.analytics.report.PaceStatus
import app.moneta.core.analytics.report.ReservePoint
import app.moneta.core.analytics.report.TrendDirection
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.model.money.Money
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlinx.datetime.DateTimeUnit

// Texts of the summary, pace, trends, categories and category screens: pure, by the domain numbers.

/** «на 26 500 ֏ больше» / «на 1 200 ֏ меньше» / «столько же». */
internal fun moreOrLess(diff: Money): String = when {
    diff.whole() > 0 -> "на ${diff.text()} больше"
    diff.whole() < 0 -> "на ${Money(-diff.amountMinor, diff.currency).text()} меньше"
    else -> "столько же"
}

/** «за 18 дней · на 26 500 ֏ больше, чем к 18 октября» under the pace amount of the summary. */
internal fun paceSummaryNote(report: PaceReport): String {
    val days = report.cumulative.size
    val head = "за $days ${ruPlural(days, "день", "дня", "дней")}"
    val delta = report.delta ?: return head
    return "$head · ${moreOrLess(delta.diff)}, ${paceBaseReference(report)}"
}

/** «чем к 18 октября» / «чем обычно к 18-му» / «чем к 18 ноября 2025» (the month is not over) or «чем в октябре» / «чем обычно» / «чем в ноябре 2025». */
internal fun paceBaseReference(report: PaceReport): String {
    val partial = report.through < report.month.lastDay
    return when (report.base) {
        PaceBase.PREVIOUS_MONTH -> {
            val date = report.baseDate
            if (partial && date != null) "чем к ${RuDates.dayMonth(date)}" else "чем в ${RuDates.prepositional(report.month.shiftedBy(-1))}"
        }
        PaceBase.AVERAGE_3 -> if (partial) "чем обычно к ${report.through.day}-му" else "чем обычно"
        PaceBase.YEAR_AGO -> {
            val ago = report.month.shiftedBy(-12)
            val date = report.baseDate
            if (partial && date != null) "чем к ${RuDates.dayMonth(date)} ${ago.year}" else "чем в ${RuDates.prepositional(ago)} ${ago.year}"
        }
    }
}

/** «на 26 500 ֏ больше, чем к 18 октября (+8 %)». */
internal fun paceHeadNote(report: PaceReport): String? {
    val delta = report.delta ?: return null
    val percent = delta.ratio?.let { " (${signedPercentText(it)})" }.orEmpty()
    return "${moreOrLess(delta.diff)}, ${paceBaseReference(report)}$percent"
}

/** Why there is nothing to compare the pace with; `null` — there is. */
internal fun paceNoBaseNote(report: PaceReport, historyStart: LocalDate?): String? = when {
    report.baseMonthsUsed > 0 -> null
    report.base == PaceBase.YEAR_AGO -> "Год назад записей нет" +
        historyStart?.let { " — история начинается с ${RuDates.genitive(it.yearMonth)} ${it.year}" }.orEmpty()
    else -> "Сравнить не с чем — истории меньше месяца"
}

/** Legend of the base line: «октябрь», «среднее за авг – окт» (only the months the base used), «ноябрь 2025». */
internal fun paceBaseName(month: YearMonth, base: PaceBase, monthsUsed: Int): String = when (base) {
    PaceBase.PREVIOUS_MONTH -> RuDates.nominative(month.shiftedBy(-1))
    PaceBase.AVERAGE_3 -> {
        val first = month.shiftedBy(-(maxOf(monthsUsed, 1)))
        val last = month.shiftedBy(-1)
        if (first == last) "среднее за ${RuDates.nominative(last)}" else "среднее за ${shortRange(first, last)}"
    }
    PaceBase.YEAR_AGO -> month.shiftedBy(-12).let { "${RuDates.nominative(it)} ${it.year}" }
}

/** «авг – окт», across years «дек 2025 – фев 2026». */
internal fun shortRange(from: YearMonth, to: YearMonth): String = if (from.year == to.year) {
    "${RuDates.monthShort(from)} – ${RuDates.monthShort(to)}"
} else {
    "${RuDates.monthShort(from)} ${from.year} – ${RuDates.monthShort(to)} ${to.year}"
}

/** Note under an envelope pace bar. */
internal fun envelopePaceNote(envelope: EnvelopePace): String {
    val ratio = envelope.spentRatio
    val spentPercent = ratio?.let(::percentText)
    return when (envelope.status) {
        PaceStatus.EVEN -> "Ровно: $spentPercent денег за ${percentText(envelope.elapsedRatio)} месяца"
        PaceStatus.FASTER -> {
            val left = envelope.budget.amountMinor - envelope.spent.amountMinor
            val tail = if (left >= 0) {
                "осталось ${Money(left, envelope.budget.currency).number()}"
            } else {
                "перерасход ${Money(-left, envelope.budget.currency).number()}"
            }
            "Быстрее месяца: $spentPercent — $tail"
        }
        PaceStatus.SLOWER -> "Медленнее месяца: $spentPercent"
        PaceStatus.NO_ALLOCATION -> "Конверт был пуст — потрачено ${envelope.spent.number()}"
        PaceStatus.PAID -> "Оплачено"
    }
}

/** «растёт 5 мес.» / «падает 4 мес.» — the streak of the trend up to the end of the window. */
internal fun trendStreakText(direction: TrendDirection, streakMonths: Int): String? = when {
    streakMonths <= 0 -> null
    direction == TrendDirection.RISING -> "растёт $streakMonths мес."
    direction == TrendDirection.FALLING -> "падает $streakMonths мес."
    else -> null
}

/** «май – октябрь · растут 2, падает 1», «май – октябрь · явных трендов нет». */
internal fun trendsSummaryLine(window: List<YearMonth>, rising: Int, falling: Int): String {
    val range = RuDates.range(window.first(), window.last())
    val parts = buildList {
        if (rising > 0) add("${ruPlural(rising, "растёт", "растут", "растут")} $rising")
        if (falling > 0) add("${ruPlural(falling, "падает", "падают", "падают")} $falling")
    }
    return if (parts.isEmpty()) "$range · явных трендов нет" else "$range · ${parts.joinToString(", ")}"
}

/** «Растёт 5 месяцев подряд» / «Падает 2 месяца подряд» on the category trend plate. */
internal fun trendPlateTitle(direction: TrendDirection, streakMonths: Int): String? {
    val months = if (streakMonths >= 2) {
        "$streakMonths ${ruPlural(streakMonths, "месяц", "месяца", "месяцев")} подряд"
    } else {
        "последние 6 месяцев"
    }
    return when (direction) {
        TrendDirection.RISING -> "Растёт $months"
        TrendDirection.FALLING -> "Падает $months"
        TrendDirection.NONE -> null
    }
}

/** «Жильё, Транспорт, Подписки, Здоровье и ещё 3». */
internal fun namesWithRest(names: List<String>, shown: Int = 4): String {
    val head = names.take(shown).joinToString(", ")
    val rest = names.size - shown
    return if (rest > 0) "$head и ещё $rest" else head
}

/** The last full month of the trends window for the period (the window ends there). */
internal fun trendsWindowEnd(period: AnalyticsPeriod, today: LocalDate): YearMonth {
    val last = period.lastMonth
    return if (last.lastDay < today) last else last.shiftedBy(-1)
}

/** Body of «Мало истории для трендов». */
internal fun notEnoughTrendsText(fullMonths: Int, required: Int, period: AnalyticsPeriod, today: LocalDate): String {
    val end = trendsWindowEnd(period, today)
    val have = when {
        fullMonths <= 0 -> "Полных месяцев пока нет."
        fullMonths <= 3 -> {
            val names = (fullMonths - 1 downTo 0).map { RuDates.nominative(end.shiftedBy(-(it))) }
            val list = if (names.size == 1) names.single() else names.dropLast(1).joinToString(", ") + " и " + names.last()
            "Сейчас есть $fullMonths: $list."
        }
        else -> "Сейчас есть $fullMonths."
    }
    val last = period.lastMonth
    val coming = if (last.lastDay >= today) " ${RuDates.monthName(last, last.year)} войдёт, когда закончится." else ""
    return "Тренд видно по $required полным месяцам. $have$coming"
}

/** Label of the comparison base chip: «К 18 октября», «Обычно к 18-му», «К 18 ноября 2025»; finished — «Октябрь»… */
internal fun comparisonBaseLabel(base: ComparisonBase, period: AnalyticsPeriod, clip: PeriodClip): String {
    val isMonth = period is AnalyticsPeriod.Month
    if (!clip.isPartial) {
        return when (base) {
            ComparisonBase.PREVIOUS -> if (isMonth) period.lastMonth.shiftedBy(-1).let { RuDates.monthName(it, it.year) } else "Прошлый ${period.noun().nominative}"
            ComparisonBase.AVERAGE_3 -> if (isMonth) "Среднее 3 мес." else "Среднее 3 периодов"
            ComparisonBase.YEAR_AGO -> "Год назад"
        }
    }
    return when (base) {
        ComparisonBase.PREVIOUS -> "К ${RuDates.dayMonth(baseThrough(period.shift(-1), clip))}"
        ComparisonBase.AVERAGE_3 -> if (isMonth) "Обычно к ${clip.through.day}-му" else "Среднее 3 периодов"
        ComparisonBase.YEAR_AGO -> {
            val date = baseThrough(period.yearAgo(), clip)
            "К ${RuDates.dayMonth(date)} ${date.year}"
        }
    }
}

/** Items of the base menu, in [ComparisonBase] order; [short] — for segments, where the whole names do not fit. */
internal fun comparisonBaseOptions(period: AnalyticsPeriod, short: Boolean = false): List<String> {
    val isMonth = period is AnalyticsPeriod.Month
    val previous = when {
        isMonth -> "Месяц назад"
        short -> "Прошлый"
        else -> "Прошлый ${period.noun().nominative}"
    }
    val average = when {
        short -> "В среднем"
        isMonth -> "Среднее 3 мес."
        else -> "Среднее 3 периодов"
    }
    return listOf(previous, average, "Год назад")
}

/** «к 18 октября +26 500 ֏ (+8 %)», «обычно к 18-му как было». */
internal fun deltaAgainst(baseLabel: String, delta: Delta): String {
    val value = when {
        delta.isNew -> "новые расходы"
        delta.diff.whole() == 0L -> "как было"
        else -> delta.diff.text(AmountSign.Explicit) + delta.ratio?.let { " (${signedPercentText(it)})" }.orEmpty()
    }
    return "${baseLabel.replaceFirstChar { it.lowercase() }} $value"
}

/** «10 категорий». */
internal fun categoriesCount(count: Int): String = "$count ${ruPlural(count, "категория", "категории", "категорий")}"

/** «5 операций». */
internal fun operationsCount(count: Int): String = "$count ${ruPlural(count, "операция", "операции", "операций")}"

/** Head of the comparison widget: «На 6 % больше, чем к 18 октября». */
internal fun compareHead(delta: Delta, period: AnalyticsPeriod, clip: PeriodClip): String {
    val reference = when {
        period !is AnalyticsPeriod.Month -> "чем в прошлом ${period.noun().prepositional}"
        clip.isPartial -> "чем к ${RuDates.dayMonth(baseThrough(period.shift(-1), clip))}"
        else -> "чем в ${RuDates.prepositional(period.month.shiftedBy(-1))}"
    }
    val ratio = delta.ratio
    return when {
        delta.isNew -> "Раньше расходов не было"
        delta.diff.whole() == 0L || ratio == null -> "Столько же, ${reference.replaceFirst("чем", "сколько")}"
        ratio > 0 -> "На ${percentText(ratio)} больше, $reference"
        else -> "На ${percentText(-ratio)} меньше, $reference"
    }
}

private val weekdaysDative = listOf("понедельникам", "вторникам", "средам", "четвергам", "пятницам", "субботам", "воскресеньям")

/** «по субботам». */
internal fun weekdayDative(day: DayOfWeek): String = "по ${weekdaysDative[day.ordinal]}"

/** Reserve value and its note: «1,6 мес.» / «≈ 1,7 мес.» / «—». */
internal fun reserveTexts(point: ReservePoint): Pair<String, String> {
    val months = point.months ?: return "—" to "запас не посчитать — нет расходов за прошлые месяцы"
    return if (point.isRough) {
        "≈ ${oneDecimal(months)} мес." to
            "накопления / средний расход · по ${point.monthsUsed} ${ruPlural(point.monthsUsed, "месяцу", "месяцам", "месяцам")} — пока грубо"
    } else {
        "${oneDecimal(months)} мес." to "накопления вне бюджета / средний расход за ${point.monthsUsed} мес."
    }
}

/** «Ноябрь, по 18-е» for the unfinished month, «Декабрь 2025» for another year than [lastMonth], else «Октябрь». */
internal fun monthHeading(month: YearMonth, isPartial: Boolean, through: LocalDate, lastMonth: YearMonth): String = when {
    isPartial -> "${RuDates.monthName(month, month.year)}, по ${through.day}-е"
    month.year != lastMonth.year -> "${RuDates.title(month)}"
    else -> RuDates.monthName(month, month.year)
}

/** «обычно к 18-му 21 600 ֏ · +7 300 ֏ (+34 %) · 8 % всех расходов». */
internal fun categoryPeriodNote(delta: Delta?, shareOfAll: Double?, clip: PeriodClip): String = buildList {
    if (delta != null) {
        val base = if (clip.isPartial && clip.period is AnalyticsPeriod.Month) "обычно к ${clip.through.day}-му" else "обычно"
        add("$base ${delta.base.text()}")
        add(
            when {
                delta.isNew -> "новая"
                delta.diff.whole() == 0L -> "как было"
                else -> delta.diff.text(AmountSign.Explicit) + delta.ratio?.let { " (${signedPercentText(it)})" }.orEmpty()
            },
        )
    }
    if (shareOfAll != null) add("${percentText(shareOfAll)} всех расходов")
}.joinToString(" · ")

/** «к среднему за 3 мес. +3 700 ֏» for a month other than the period's. */
internal fun againstAverageNote(amount: Money, average: Money?): String {
    average ?: return ""
    val diff = Money(amount.amountMinor - average.amountMinor, amount.currency)
    return "к среднему за 3 мес. ${if (diff.whole() == 0L) "как было" else diff.text(AmountSign.Explicit)}"
}

/** Days 1, 10, 20 and the last of a month as x indexes of a daily chart. */
internal fun monthDayTicks(length: Int): List<Int> = listOf(0, 9, 19, length - 1)

/** «12 ноября» for the day [index] (0-based) of [month]. */
internal fun dayOfMonth(month: YearMonth, index: Int): LocalDate = month.firstDay.plus(index, DateTimeUnit.DAY)
