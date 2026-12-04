package app.moneta.feature.widgets

import app.moneta.core.budget.BudgetHealth
import app.moneta.core.designsystem.format.AmountSign
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

enum class FreeTone { POSITIVE, NEGATIVE, ZERO, NOT_STARTED }

data class FreeWidgetUi(val title: String, val amount: String, val note: String, val tone: FreeTone)

fun freeWidgetUi(health: BudgetHealth, today: LocalDate, hidden: Boolean): FreeWidgetUi = when (health) {
    is BudgetHealth.Tracked -> {
        val toAssign = health.toAssign
        val (note, tone) = when {
            toAssign.amountMinor > 0 -> "нераспределено" to FreeTone.POSITIVE
            toAssign.amountMinor < 0 -> "больше, чем есть" to FreeTone.NEGATIVE
            else -> "всё распределено" to FreeTone.ZERO
        }
        FreeWidgetUi("Свободно · ${monthLower(health.month)}", widgetAmount(toAssign, hidden, AmountSign.Auto), note, tone)
    }
    BudgetHealth.NotStarted -> FreeWidgetUi(
        title = "Свободно · ${monthLower(YearMonth(today.year, today.month))}",
        amount = "—",
        note = "бюджет ещё не начат",
        tone = FreeTone.NOT_STARTED,
    )
}
