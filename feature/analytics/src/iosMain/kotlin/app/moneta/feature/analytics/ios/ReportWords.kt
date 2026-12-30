package app.moneta.feature.analytics.ios

import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.PeriodClip
import app.moneta.core.analytics.baseThrough
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.report.Delta
import app.moneta.core.analytics.report.PaceBase
import app.moneta.core.analytics.report.PaceReport
import app.moneta.core.analytics.yearAgo
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.model.money.Money
import app.moneta.feature.analytics.state.RuMonths
import app.moneta.feature.analytics.state.label
import app.moneta.feature.analytics.ui.byMonthText
import app.moneta.feature.analytics.ui.dayText
import app.moneta.feature.analytics.ui.monthsWord
import app.moneta.feature.analytics.ui.noun
import app.moneta.feature.analytics.ui.shiftedBy
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.unitMinor
import app.moneta.feature.analytics.ui.whole
import kotlin.math.abs
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth

/** The segments of a comparison, in the order of [ComparisonBase]; «Прошлый квартал» is cut there. */
internal fun comparisonTitles(period: AnalyticsPeriod): List<String> =
    listOf(if (period is AnalyticsPeriod.Month) "Месяц назад" else "Прошлый", "В среднем", "Год назад")

/** An average is an estimate: «≈ 232 700 ֏». */
internal fun Money.near(sign: AmountSign = AmountSign.Auto): String {
    val step = when (abs(whole())) {
        in 0 until 100 -> 1L
        in 100 until 1_000 -> 10L
        in 1_000 until 100_000 -> 100L
        in 100_000 until 1_000_000 -> 1_000L
        else -> 10_000L
    }
    val rounded = (abs(whole()) + step / 2) / step * step * if (amountMinor < 0) -1 else 1
    return "≈\u00A0" + Money(rounded * unitMinor(currency), currency).text(sign)
}

/** The difference, «≈» when it is against an average. */
internal fun Money.difference(average: Boolean): String = if (average) near(AmountSign.Explicit) else text(AmountSign.Explicit)

/** «за 24 дня», «за месяц». */
internal fun spanText(days: Int, partial: Boolean): String = if (partial) "за $days ${ruPlural(days, "день", "дня", "дней")}" else "за месяц"

/** Of a whole period — «за квартал», «за год». */
internal fun spanText(clip: PeriodClip): String =
    if (clip.isPartial) spanText(clip.elapsedDays, true) else "за ${clip.period.noun().nominative}"

/** «к 24 ноября», «к ноябрю»; of the average — «к среднему за 3 месяца на 24-е», «к среднему за 3 месяца». */
internal fun againstText(base: ComparisonBase, clip: PeriodClip, today: LocalDate): String {
    val month = clip.period is AnalyticsPeriod.Month
    val ofBase = when (base) {
        ComparisonBase.AVERAGE_3 -> return if (month) averageText(3, clip.through.takeIf { clip.isPartial }) else averageText(clip)
        ComparisonBase.PREVIOUS -> clip.period.shift(-1)
        ComparisonBase.YEAR_AGO -> clip.period.yearAgo()
    }
    return when {
        clip.isPartial -> "к ${dayText(baseThrough(ofBase, clip), today)}"
        month -> byMonthText(ofBase.lastMonth, today)
        base == ComparisonBase.YEAR_AGO && clip.period !is AnalyticsPeriod.Year -> "к тому же ${clip.period.noun().dative} год назад"
        else -> "к прошлому ${clip.period.noun().dative}"
    }
}

/** «к среднему за 3 квартала», of an unfinished one — «… на тот же день». */
private fun averageText(clip: PeriodClip): String {
    val periods = when (clip.period) {
        is AnalyticsPeriod.Month -> "месяца"
        is AnalyticsPeriod.Quarter -> "квартала"
        is AnalyticsPeriod.Year -> "года"
        is AnalyticsPeriod.Custom -> "периода"
    }
    return "к среднему за 3 $periods" + if (clip.isPartial) " на тот же день" else ""
}

private fun averageText(months: Int, through: LocalDate?): String =
    "к среднему за $months ${monthsWord(months)}" + (through?.let { " на ${it.day}-е" } ?: "")

/** The same of the pace: its average takes as many months as the history has. */
internal fun paceAgainst(report: PaceReport, today: LocalDate): String {
    val partial = report.through < AnalyticsPeriod.Month(report.month).to
    if (report.base == PaceBase.AVERAGE_3) return averageText(report.baseMonthsUsed, report.through.takeIf { partial })
    val date = report.baseDate
    val months = if (report.base == PaceBase.YEAR_AGO) 12 else 1
    return if (partial && date != null) "к ${dayText(date, today)}" else byMonthText(report.month.shiftedBy(-months), today)
}

/** «+27 700 ֏ к 24 ноября»; `null` — there is nothing to compare with. */
internal fun deltaNote(delta: Delta?, average: Boolean, against: String): String? = delta?.let { "${it.diff.difference(average)} $against" }

/** «Больше обычного», «Меньше, чем в ноябре», «Больше, чем год назад». */
internal fun comparedTitle(word: String, base: ComparisonBase, clip: PeriodClip): String = when (base) {
    ComparisonBase.AVERAGE_3 -> "$word обычного"
    ComparisonBase.PREVIOUS -> if (clip.period is AnalyticsPeriod.Month) {
        "$word, чем в ${RuMonths.prepositional(clip.period.shift(-1).lastMonth)}"
    } else {
        "$word, чем в прошлом ${clip.period.noun().prepositional}"
    }
    ComparisonBase.YEAR_AGO -> "$word, чем год назад"
}

/** «Декабрь» of this year, «Декабрь 2025»; another period by its label — «IV квартал 2026», «2026». */
internal fun periodText(period: AnalyticsPeriod, today: LocalDate): String =
    if (period is AnalyticsPeriod.Month) monthLabel(period.month, today.yearMonth) else period.label()

internal fun LocalDate.isIn(period: AnalyticsPeriod): Boolean = yearMonth == period.lastMonth
