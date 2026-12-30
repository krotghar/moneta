package app.moneta.feature.analytics.ui

import app.moneta.core.analytics.AnalyticsFlow
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.baseThrough
import app.moneta.core.analytics.report.CategoryDelta
import app.moneta.core.analytics.report.CategoryShare
import app.moneta.core.analytics.report.DeltaHint
import app.moneta.core.analytics.report.PeriodReview
import app.moneta.core.designsystem.component.DeltaValue
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth

/** A year stays a year; a month, a quarter or a range show their last month, but not a later one than [today]'s. */
internal fun reviewPeriod(period: AnalyticsPeriod, today: LocalDate): AnalyticsPeriod =
    if (period is AnalyticsPeriod.Year) period else AnalyticsPeriod.Month(minOf(period.lastMonth, today.yearMonth))

/** [date] — the day of a record that opens that day's operations. */
internal data class RecordRow(val icon: String, val title: String, val value: String, val note: String?, val date: LocalDate? = null)

internal sealed interface ReviewSlide {
    data class Totals(
        val title: String,
        val periodNote: String?,
        val income: Money,
        val expense: Money,
        val savings: Money,
        val incomeDelta: DeltaValue?,
        val expenseDelta: DeltaValue?,
        val savingsDelta: DeltaValue?,
        val baseNote: String?,
        val transfers: Pair<String, String>?,
    ) : ReviewSlide

    data class SavingsRate(
        val rate: Double?,
        val text: String,
        val average: String?,
        val base: String?,
        /** The number of months the rate is the best of; `null` — it is not. */
        val best: Int?,
    ) : ReviewSlide

    data class Categories(
        val rising: CategoryDelta?,
        val falling: CategoryDelta?,
        val largest: CategoryShare?,
        val note: String?,
    ) : ReviewSlide

    data class Biggest(val flow: AnalyticsFlow, val shareText: String?) : ReviewSlide

    data class Records(val rows: List<RecordRow>) : ReviewSlide

    data class Empty(val text: String) : ReviewSlide
}

internal const val NO_INCOME_RATE_TEXT = "Доходов не было — норму не посчитать"

internal fun reviewSlides(review: PeriodReview, today: LocalDate): List<ReviewSlide> {
    if (!review.hasFlows) return listOf(ReviewSlide.Empty(emptyReviewText(review.clip.period, review.clip.isPartial)))
    return listOfNotNull(
        totalsSlide(review),
        savingsRateSlide(review),
        categoriesSlide(review),
        review.biggestExpense?.let { ReviewSlide.Biggest(it.flow, biggestShareText(it.flow.amount, review.totals.expense)) },
        recordsSlide(review, today),
    )
}

/** «12 % всех расходов»; `null` when refunds made the expense smaller than the operation. */
private fun biggestShareText(amount: Money, expense: Money): String? =
    if (amount.amountMinor > expense.amountMinor) null else shareText(amount, expense)?.let { "$it всех расходов" }

private fun emptyReviewText(period: AnalyticsPeriod, partial: Boolean): String {
    val place = when (period) {
        is AnalyticsPeriod.Year -> "${period.year} году"
        else -> RuDates.prepositional(period.lastMonth)
    }
    return if (partial) "В $place операций пока нет" else "В $place операций не было"
}

private fun totalsSlide(review: PeriodReview): ReviewSlide.Totals {
    val period = review.clip.period
    val title = when (period) {
        is AnalyticsPeriod.Year -> "Итоги ${period.year} года"
        else -> "Итоги ${RuDates.genitive(period.lastMonth)}"
    }
    return ReviewSlide.Totals(
        title = title,
        periodNote = if (review.clip.isPartial) "по ${RuDates.dayMonth(review.clip.through)}" else null,
        income = review.totals.income,
        expense = review.totals.expense,
        savings = review.totals.savings,
        incomeDelta = review.income?.toDeltaValue(withCurrency = true, withPercent = true),
        expenseDelta = review.expense?.toDeltaValue(withCurrency = true, withPercent = true),
        savingsDelta = review.savings?.toDeltaValue(withCurrency = true),
        baseNote = baseNote(review),
        transfers = savingsTransfersLine(review.totals.savingsTransfers),
    )
}

/** «к 18 октября», «против октября», «против 2025 года»; without a base — why there is none. */
private fun baseNote(review: PeriodReview): String {
    val period = review.clip.period
    val base = review.base ?: return when (period) {
        is AnalyticsPeriod.Year -> if ((review.historyStart?.year ?: period.year) < period.year) {
            "Сравнивать не с чем: прошлый год в истории неполный"
        } else {
            "Сравнивать пока не с чем: это первый год истории"
        }
        else -> "Сравнивать пока не с чем: это первый месяц истории"
    }
    val partial = review.clip.isPartial
    return when (base) {
        is AnalyticsPeriod.Year -> if (partial) "к ${basePartialDay(base, review)}" else "против ${base.year} года"
        else -> if (partial) "к ${basePartialDay(base, review)}" else "против ${RuDates.genitive(base.lastMonth)}"
    }
}

private fun basePartialDay(base: AnalyticsPeriod, review: PeriodReview): String {
    val through = baseThrough(base, review.clip)
    return if (base is AnalyticsPeriod.Year) "${RuDates.dayMonth(through)} ${through.year}" else RuDates.dayMonth(through)
}

private fun savingsRateSlide(review: PeriodReview): ReviewSlide.SavingsRate {
    val rate = review.totals.savingsRate
    val isYear = review.clip.period is AnalyticsPeriod.Year
    val baseRate = review.baseTotals?.savingsRate
    val baseWord = if (isYear) "прошлый год" else "прошлый месяц"
    val base = baseRate?.let { value ->
        val upTo = if (review.clip.isPartial) " ${baseNote(review)}" else ""
        "$baseWord$upTo — ${savingsRateText(value)}"
    }
    return ReviewSlide.SavingsRate(
        rate = rate,
        text = rate?.let(::savingsRateText) ?: NO_INCOME_RATE_TEXT,
        average = review.averageSavingsRate
            ?.takeIf { review.averageMonths >= 2 && (review.clip.period is AnalyticsPeriod.Month || review.clip.isPartial) }
            ?.let { "в среднем ≈\u00A0${savingsRateText(it)} за ${review.averageMonths} мес." },
        base = base,
        best = review.records.bestSavingsOfMonths,
    )
}

private fun categoriesSlide(review: PeriodReview): ReviewSlide.Categories? {
    if (review.base != null) {
        val note = if (review.rising != null) "Больше всего выросла" else "Заметно ни одна категория не выросла"
        return ReviewSlide.Categories(review.rising, review.falling, null, note)
    }
    val largest = review.largest ?: return null
    return ReviewSlide.Categories(null, null, largest, "Больше всего ушло на")
}

/** The small word next to a grown category: «новая», «подорожала с ноября». */
internal fun deltaHintText(hint: DeltaHint?): String? = when (hint) {
    DeltaHint.NewCategory -> "новая"
    is DeltaHint.PriceIncrease -> "подорожала с ${RuDates.genitive(hint.since.yearMonth)}"
    null -> null
}

private fun recordsSlide(review: PeriodReview, today: LocalDate): ReviewSlide.Records? {
    val records = review.records
    val rows = buildList {
        records.maxMonth?.let {
            add(RecordRow("calendar_month", "Самый дорогой месяц", it.values.expense.text(), monthNote(it.month, it.isPartial)))
        }
        records.minMonth?.let { add(RecordRow("trending_down", "Самый экономный месяц", it.values.expense.text(), RuDates.monthName(it.month, it.month.year))) }
        records.bestSavingsMonth?.let { month ->
            month.values.savingsRate?.let { add(RecordRow("savings", "Лучшая норма сбережений", savingsRateText(it), RuDates.monthName(month.month, month.month.year))) }
        }
        records.maxDay?.let {
            add(RecordRow("local_fire_department", "Самый дорогой день", it.amount.text(), dayText(it.date, today), it.date))
            add(RecordRow("event_available", "Дней без трат", "${records.noSpendDays} из ${records.elapsedDays}", null))
        }
    }
    return rows.takeIf { it.isNotEmpty() }?.let(ReviewSlide::Records)
}

private fun monthNote(month: YearMonth, partial: Boolean): String =
    if (partial) "${RuDates.monthName(month, month.year)} · пока" else RuDates.monthName(month, month.year)
