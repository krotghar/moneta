package app.moneta.feature.widgets

import app.moneta.core.analytics.report.PACE_EVEN_TOLERANCE
import app.moneta.core.analytics.report.PaceStatus
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.math.abs

sealed interface PaceInput {
    val month: YearMonth

    /** Not configured, before the start month, or nothing allocated (allocated ≤ 0). */
    data class Empty(override val month: YearMonth) : PaceInput

    data class Active(override val month: YearMonth, val today: LocalDate, val allocated: Money, val spent: Money) : PaceInput
}

fun paceInputOf(snapshot: BudgetSnapshot, today: LocalDate): PaceInput {
    val month = YearMonth(today.year, today.month)
    val active = (snapshot as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active ?: return PaceInput.Empty(month)
    val allocated = active.envelopes.sumOf { it.allocated.total.amountMinor }
    if (allocated <= 0L) return PaceInput.Empty(month)
    val spent = -active.envelopes.sumOf { it.activity.total.amountMinor }
    return PaceInput.Active(month, today, Money(allocated, active.mainCurrency), Money(spent, active.mainCurrency))
}

sealed interface PaceWidgetUi {
    val title: String

    data class Empty(
        override val title: String,
        val headline: String,
        val text: String,
        val compactHeadline: String,
        val compactText: String,
    ) : PaceWidgetUi

    data class Data(
        override val title: String,
        val daysText: String,
        val leftLabel: String,
        val allocatedText: String,
        val leftAmount: String,
        val perDayText: String,
        val perDayShort: String,
        val note: String,
        val elapsedNote: String,
        val spentFraction: Float,
        val elapsedFraction: Float,
        val isOver: Boolean,
    ) : PaceWidgetUi
}

fun paceWidgetUi(input: PaceInput, hidden: Boolean): PaceWidgetUi {
    val title = "Темп · ${monthLower(input.month)}"
    if (input !is PaceInput.Active) {
        return PaceWidgetUi.Empty(
            title = title,
            headline = "Бюджет на ${monthLower(input.month)} не распределён",
            text = "Распределите деньги по конвертам — покажем, сколько можно тратить в день.",
            compactHeadline = "Бюджет не распределён",
            compactText = "Распределите — покажем темп.",
        )
    }
    val length = input.month.lastDay.day
    val elapsedDays = input.today.day
    val daysLeft = length - elapsedDays
    val elapsedRatio = elapsedDays.toDouble() / length
    val allocated = input.allocated
    val spent = input.spent
    val remaining = allocated - spent
    val isOver = spent.amountMinor > allocated.amountMinor

    val leftLabel: String
    val perDayText: String
    val perDayShort: String
    when {
        isOver -> {
            leftLabel = "Сверх распределённого"
            perDayText = "потрачено больше распределённого"
            perDayShort = "больше распределённого"
        }
        daysLeft > 0 -> {
            val per = Money(remaining.amountMinor / daysLeft, remaining.currency)
            val days = "$daysLeft ${ruPlural(daysLeft, "день", "дня", "дней")}"
            leftLabel = "Осталось на $days"
            perDayShort = "≈ ${widgetAmount(per, hidden)} в день"
            perDayText = "$perDayShort · $days"
        }
        else -> {
            leftLabel = "Осталось на сегодня"
            perDayShort = "≈ ${widgetAmount(remaining, hidden)} на сегодня"
            perDayText = perDayShort
        }
    }

    val ratio = spent.amountMinor.toDouble() / allocated.amountMinor
    val status = when {
        abs(ratio - elapsedRatio) <= PACE_EVEN_TOLERANCE -> PaceStatus.EVEN
        ratio > elapsedRatio -> PaceStatus.FASTER
        else -> PaceStatus.SLOWER
    }
    val tail = "${widgetPercent(ratio)} денег за ${widgetPercent(elapsedRatio)} месяца"
    val note = when (status) {
        PaceStatus.EVEN -> "Ровно: $tail"
        PaceStatus.FASTER -> "Быстрее месяца: $tail"
        else -> "Медленнее месяца: $tail"
    }
    return PaceWidgetUi.Data(
        title = title,
        daysText = "$elapsedDays из $length ${ruPlural(length, "дня", "дней", "дней")}",
        leftLabel = leftLabel,
        allocatedText = "распределено ${widgetAmount(allocated, hidden)}",
        leftAmount = widgetAmount(remaining, hidden, AmountSign.Auto),
        perDayText = perDayText,
        perDayShort = perDayShort,
        note = note,
        elapsedNote = "прошло ${widgetPercent(elapsedRatio)} месяца",
        spentFraction = ratio.toFloat().coerceIn(0f, 1f),
        elapsedFraction = elapsedRatio.toFloat().coerceIn(0f, 1f),
        isOver = isOver,
    )
}
