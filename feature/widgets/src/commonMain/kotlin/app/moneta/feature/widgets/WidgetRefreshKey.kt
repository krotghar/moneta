package app.moneta.feature.widgets

import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate

/** What the widgets show; equal keys mean nothing to redraw. [free] is the «Свободно» of the month, null before the start. */
data class WidgetDataKey(val pace: PaceInput, val free: Money?)

/** One snapshot gives both widgets: «Свободно» is the free money of an active month. */
fun widgetDataKeyOf(snapshot: BudgetSnapshot, today: LocalDate): WidgetDataKey =
    WidgetDataKey(
        pace = paceInputOf(snapshot, today),
        free = ((snapshot as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active)?.free?.total,
    )
