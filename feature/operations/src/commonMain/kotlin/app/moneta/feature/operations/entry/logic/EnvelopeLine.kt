package app.moneta.feature.operations.entry.logic

import app.moneta.core.budget.DraftBudget
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.Account
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth

/** The last row of the amount field: the envelope of the category (or free money) as it will be after saving. */
internal data class EnvelopeLineUi(val label: String, val amount: String, val negative: Boolean)

/** Where the money of the draft goes in the budget (8.1). */
internal sealed interface BudgetTarget {
    data object Free : BudgetTarget

    data class Envelope(val categoryId: CategoryId) : BudgetTarget
}

internal object EnvelopeLine {

    /**
     * What the draft changes in the budget: a budget expense without a category and money coming into the budget —
     * free money; an expense with a category or a refund (an income with an expense category) — that envelope.
     * `null` when the budget does not move: an off-budget account, a transfer within the budget or outside it.
     */
    fun targetOf(kind: EntryKind, from: Account?, to: Account?, categoryId: CategoryId?, categories: List<Category>): BudgetTarget? {
        if (from == null) return null
        val envelope = categoryId?.let { BudgetTarget.Envelope(it) }
        return when (kind) {
            EntryKind.Expense -> if (from.inBudget) envelope ?: BudgetTarget.Free else null
            EntryKind.Income -> when {
                !from.inBudget -> null
                categories.firstOrNull { it.id == categoryId }?.kind == CategoryKind.EXPENSE -> envelope
                else -> BudgetTarget.Free
            }
            EntryKind.Transfer -> when {
                to == null -> null
                from.inBudget && !to.inBudget -> envelope ?: BudgetTarget.Free
                !from.inBudget && to.inBudget -> BudgetTarget.Free
                else -> null
            }
        }
    }

    /**
     * The row for [target] in the month of [date]; `null` without a budget, before its start or while [budget] is
     * still of another month. Another month than today's is named: «конверт «Продукты» в ноябре».
     */
    fun of(target: BudgetTarget?, budget: DraftBudget?, date: LocalDate, categories: List<Category>, today: LocalDate): EnvelopeLineUi? {
        if (target == null || budget == null) return null
        val month = date.yearMonth
        if (budget.after.month != month) return null
        val monthText = if (month == today.yearMonth) "" else " ${RuDates.inMonth(month, today.year)}"
        val noRate = if (budget.draftWithoutRate) " · нет курса" else ""
        return when (target) {
            BudgetTarget.Free -> {
                val free = budget.free() ?: return null
                line("свободно$monthText", free, noRate)
            }
            is BudgetTarget.Envelope -> {
                val envelope = budget.envelope(target.categoryId) ?: return null
                val name = categories.firstOrNull { it.id == target.categoryId }?.name ?: return null
                val available = envelope.available.total
                val state = when {
                    available.amountMinor < 0 -> " · перерасход"
                    envelope.covered.total.amountMinor > 0 -> " · докроет родитель"
                    else -> ""
                }
                line("конверт «$name»$monthText$state", available, noRate)
            }
        }
    }

    private fun line(label: String, amount: Money, noRate: String) =
        EnvelopeLineUi(label + noRate, formatAmount(amount, AmountSign.Auto), amount.amountMinor < 0)
}
