package app.moneta.feature.budget.state

import app.moneta.core.designsystem.format.ruCount
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum

/** New allocations of one quick action of «Распределить»; [before] — the values to put back on «Вернуть». */
internal data class AllocatePlan(
    val after: Map<CategoryId, Money>,
    val before: Map<CategoryId, Money>,
    /** What the action wanted to add in all; more than [added] when free money ran out. */
    val wanted: Money,
    val added: Money,
    /** The last envelope got only a part of its minus: free money ran out on it. */
    val partial: Boolean = false,
) {
    val count: Int get() = after.size
    val isEmpty: Boolean get() = after.isEmpty()
}

/** A quick action chip: shown while [label] is non-null; [enabled] false — nothing left to do right now. */
internal data class BulkChip(val label: String, val enabled: Boolean)

/** Quick actions over all the rows of «Распределить». */
internal object AllocateBulk {

    /** The rows the chips are shown by: the row being typed into counts as it was before the first key. */
    fun shownRows(rows: List<AllocateRow>, typingBase: AllocateRow?): List<AllocateRow> =
        if (typingBase == null) rows else rows.map { if (it.categoryId == typingBase.categoryId) typingBase else it }

    /**
     * «Как в <месяце>»: shown by [shown] rows so the chip row does not come and go while typing; the amount and the
     * action follow the [live] rows. Nothing left to repeat — the chip stays, without the amount and disabled.
     */
    fun lastMonthState(shown: List<AllocateRow>, live: List<AllocateRow>, currency: CurrencyCode, monthPrepositional: String): BulkChip? {
        if (lastMonth(shown, currency).isEmpty) return null
        val plan = lastMonth(live, currency)
        return lastMonthChip(plan, monthPrepositional)?.let { BulkChip(it, enabled = true) } ?: BulkChip("Пустые как в $monthPrepositional", enabled = false)
    }

    /** «Покрыть перерасход» by the same rule as [lastMonthState]. */
    fun coverState(shown: List<AllocateRow>, live: List<AllocateRow>, currency: CurrencyCode): BulkChip? {
        if (covered(shown).none { it.heldOverspending != null }) return null
        return coverChip(live, currency)?.let { BulkChip(it, enabled = true) } ?: BulkChip(COVER_NAME, enabled = false)
    }

    /** A parent's draft may cover its subcategories once written: covering waits until every amount is in the budget. */
    fun canCover(live: List<AllocateRow>): Boolean = live.none { it.pending }

    /**
     * Every envelope empty this month gets what it had allocated last month; typed amounts and archived categories are
     * left alone.
     */
    fun lastMonth(rows: List<AllocateRow>, currency: CurrencyCode): AllocatePlan {
        val picked = rows.filter { it.allocated.isZero && it.lastMonthAllocated != null && !it.archived }
        val added = picked.map { it.lastMonthAllocated!! }.sum(currency)
        return AllocatePlan(
            after = picked.associate { it.categoryId to it.lastMonthAllocated!! },
            before = picked.associate { it.categoryId to it.allocated },
            wanted = added,
            added = added,
        )
    }

    /**
     * Brings every envelope in the red back to zero, in list order, while [free] lasts; the one where it runs out gets
     * the rest. Each row covers only its own minus: a subcategory's remainder is added to it, not to the parent.
     */
    fun coverAll(rows: List<AllocateRow>, free: Money): AllocatePlan {
        val currency = free.currency
        val overspent = covered(rows).mapNotNull { row -> row.heldOverspending?.let { row to it } }
        val wanted = overspent.map { it.second }.sum(currency)
        var left = free.amountMinor.coerceAtLeast(0)
        val after = mutableMapOf<CategoryId, Money>()
        val before = mutableMapOf<CategoryId, Money>()
        var partial = false
        for ((row, need) in overspent) {
            if (left == 0L) break
            val amount = minOf(need.amountMinor, left)
            left -= amount
            partial = amount < need.amountMinor
            after[row.categoryId] = row.allocated + Money(amount, currency)
            before[row.categoryId] = row.allocated
        }
        return AllocatePlan(after, before, wanted, Money(free.amountMinor.coerceAtLeast(0) - left, currency), partial)
    }

    /**
     * What «Вернуть» puts back: only the envelopes still holding what the action set; one changed by hand after the
     * action keeps the hand amount. An envelope gone from the list (archived and brought to zero) is put back too.
     */
    fun undo(plan: AllocatePlan, rows: List<AllocateRow>): Map<CategoryId, Money> {
        val now = rows.associate { it.categoryId to it.allocated }
        return plan.before.filterKeys { id -> id !in now || now[id] == plan.after[id] }
    }

    /** «Пустые как в ноябре · 273 000»; null when no empty envelope had money last month. */
    fun lastMonthChip(plan: AllocatePlan, monthPrepositional: String): String? =
        if (plan.isEmpty) null else "Пустые как в $monthPrepositional · ${AllocateEditor.plain(plan.wanted)}"

    /** «Покрыть перерасход · 5 300»; null when nothing is in the red. */
    fun coverChip(rows: List<AllocateRow>, currency: CurrencyCode): String? {
        val overspent = covered(rows).mapNotNull { it.heldOverspending }
        if (overspent.isEmpty()) return null
        return "$COVER_NAME · ${AllocateEditor.plain(overspent.sum(currency))}"
    }

    /** What the snackbar says after the action. */
    fun doneText(plan: AllocatePlan): String = when {
        plan.isEmpty -> "Свободных денег нет — покрывать нечем"
        plan.added.amountMinor < plan.wanted.amountMinor -> {
            val full = plan.count - if (plan.partial) 1 else 0
            val covered = if (full == 0) "Хватило только на часть" else "Хватило на ${envelopes(full)}"
            "$covered · не хватает ${AllocateEditor.plain(plan.wanted - plan.added)}"
        }
        else -> "Распределено в ${envelopes(plan.count)}"
    }

    /**
     * The rows covering is about, the same the overspending is counted over: what is spent without a category waits to be
     * sorted out, not to be paid for.
     */
    private fun covered(rows: List<AllocateRow>): List<AllocateRow> = rows.filter { it.categoryId != CategoryId.UNCATEGORIZED }

    private const val COVER_NAME = "Покрыть перерасход"

    private fun envelopes(count: Int): String = ruCount(count, "конверт", "конверта", "конвертов")
}
