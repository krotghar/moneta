package app.moneta.core.budget

import app.moneta.core.model.money.Money
import kotlinx.datetime.YearMonth

sealed interface BudgetHealth {
    data object NotStarted : BudgetHealth

    /** [toAssign] — the shown «Свободно» of [month]; [overspend] — Σ of negative available of its envelopes after coverage from the group's own envelope, ≥ 0. */
    data class Tracked(val month: YearMonth, val toAssign: Money, val overspend: Money) : BudgetHealth {
        val status: Status get() = if (overspend.amountMinor > toAssign.amountMinor) Status.Short else Status.Ok
    }

    enum class Status { Ok, Short }
}

internal fun BudgetSnapshot.toHealth(): BudgetHealth {
    val active = (this as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active ?: return BudgetHealth.NotStarted
    val overspend = active.envelopes.sumOf { maxOf(0L, -it.available.total.amountMinor) }
    return BudgetHealth.Tracked(active.month, active.free.total, Money(overspend, active.mainCurrency))
}
