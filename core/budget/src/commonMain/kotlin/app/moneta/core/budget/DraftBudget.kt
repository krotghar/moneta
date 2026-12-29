package app.moneta.core.budget

import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput

/** What the entry screen is about to save: [removed] — the operation being edited, [added] — the typed draft. */
data class DraftChange(val removed: OperationId?, val added: OperationInput?) {
    companion object {
        val NONE = DraftChange(null, null)
    }
}

/** A month without the draft ([before]) and with it ([after]); [draftWithoutRate] — the draft has no rate to count. */
data class DraftBudget(val before: BudgetMonth, val after: BudgetMonth, val draftWithoutRate: Boolean) {

    /** The envelope of [categoryId] after saving; `null` before the budget start. */
    fun envelope(categoryId: CategoryId): Envelope? =
        (after as? BudgetMonth.Active)?.envelopes?.firstOrNull { it.categoryId == categoryId }

    /**
     * Free money after saving, less what spending without a category takes from it: such spending overspends
     * «Без категории», and the budget takes that from free money the next month. `null` before the budget start.
     */
    fun free(): Money? {
        val active = after as? BudgetMonth.Active ?: return null
        // An edit that takes spending away from «Без категории» gives nothing back: it was not taken from this month.
        val grown = maxOf(0L, uncategorizedOverspend(after) - uncategorizedOverspend(before))
        return Money(active.free.total.amountMinor - grown, active.free.total.currency)
    }

    private fun uncategorizedOverspend(month: BudgetMonth): Long {
        val available = (month as? BudgetMonth.Active)?.envelopes
            ?.firstOrNull { it.categoryId == CategoryId.UNCATEGORIZED }?.available?.total?.amountMinor ?: 0L
        return maxOf(0L, -available)
    }
}

/** A month counted with [typed] amounts that are not saved yet: tells which of them [snapshot] already shows. */
data class TypedBudget(val typed: Map<CategoryId, Money>, val snapshot: BudgetSnapshot)
