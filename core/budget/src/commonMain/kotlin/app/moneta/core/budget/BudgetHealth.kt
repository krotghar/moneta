package app.moneta.core.budget

import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import kotlinx.datetime.YearMonth

sealed interface BudgetHealth {
    data object NotStarted : BudgetHealth

    /**
     * [toAssign] — the shown «Свободно» of [month]; [overspend] — Σ of negative available of its envelopes after coverage
     * from the group's own envelope, ≥ 0; [envelopeOverspend] — the same without «Без категории», whose minus is fixed by
     * categorizing the operations, not by money.
     */
    data class Tracked(
        val month: YearMonth,
        val toAssign: Money,
        val overspend: Money,
        val envelopeOverspend: Money = Money(0, overspend.currency),
    ) : BudgetHealth {
        val status: Status
            get() = when {
                overspend.amountMinor > toAssign.amountMinor -> Status.Short
                envelopeOverspend.amountMinor > 0 -> Status.Overspent
                else -> Status.Ok
            }
    }

    /** [Short] — the free money does not cover the minuses; [Overspent] — it does, but envelopes still wait to be covered. */
    enum class Status { Ok, Overspent, Short }
}

/** Envelopes below zero after the group coverage, without «Без категории»: what «Перерасход» on the budget lists. */
fun BudgetMonth.Active.overspent(): List<Envelope> =
    envelopes.filter { it.isOverspent && it.categoryId != CategoryId.UNCATEGORIZED }

internal fun BudgetSnapshot.toHealth(): BudgetHealth {
    val active = (this as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active ?: return BudgetHealth.NotStarted
    val overspend = active.envelopes.sumOf { maxOf(0L, -it.available.total.amountMinor) }
    val envelopeOverspend = active.overspent().sumOf { -it.available.total.amountMinor }
    return BudgetHealth.Tracked(
        active.month,
        active.free.total,
        Money(overspend, active.mainCurrency),
        Money(envelopeOverspend, active.mainCurrency),
    )
}
