package app.moneytracker.feature.budget.state

import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.Money

/**
 * An amount typed for an envelope until the budget shows it. [known] — the values the budget itself held or passed
 * through while this envelope was being typed (its value before and the earlier drafts): late snapshots may still
 * show them. [written] — saved, waiting for a snapshot with [value].
 */
internal data class Draft(val value: Money, val known: Set<Money>, val written: Boolean = false)

internal object AllocateDrafts {

    /** A new draft; typing the value the envelope already has as a draft changes nothing. [shown] — the budget's value now. */
    fun put(all: Map<CategoryId, Draft>, categoryId: CategoryId, value: Money, shown: Money): Map<CategoryId, Draft> {
        val existing = all[categoryId]
        if (existing?.value == value) return all
        val known = existing?.let { it.known + it.value } ?: setOf(shown)
        return all + (categoryId to Draft(value, known))
    }

    /** The write of [value] went through; a value typed meanwhile stays a draft to write. */
    fun markWritten(all: Map<CategoryId, Draft>, categoryId: CategoryId, value: Money): Map<CategoryId, Draft> {
        val current = all[categoryId] ?: return all
        return if (current.value == value && !current.written) all + (categoryId to current.copy(written = true)) else all
    }

    /**
     * Drops a written draft when the budget shows its value or one it never had before (an outside change). Snapshots
     * that still show an earlier value are late ones and prove nothing.
     */
    fun reconcile(all: Map<CategoryId, Draft>, shown: Map<CategoryId, Money>): Map<CategoryId, Draft> =
        all.filter { (id, draft) ->
            val now = shown[id]
            !draft.written || now == null || (now != draft.value && now in draft.known)
        }
}
