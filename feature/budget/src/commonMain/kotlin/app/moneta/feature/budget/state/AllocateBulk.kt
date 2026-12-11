package app.moneta.feature.budget.state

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
) {
    val count: Int get() = after.size
    val isEmpty: Boolean get() = after.isEmpty()
}

/** Quick actions over all the rows of «Распределить». */
internal object AllocateBulk {

    /** Every envelope empty this month gets what it had allocated last month; typed amounts are left alone. */
    fun lastMonth(rows: List<AllocateRow>, currency: CurrencyCode): AllocatePlan {
        val picked = rows.filter { it.allocated.isZero && it.lastMonthAllocated != null }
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
        val overspent = rows.mapNotNull { row -> row.heldOverspending?.let { row to it } }
        val wanted = overspent.map { it.second }.sum(currency)
        var left = free.amountMinor.coerceAtLeast(0)
        val after = mutableMapOf<CategoryId, Money>()
        val before = mutableMapOf<CategoryId, Money>()
        for ((row, need) in overspent) {
            if (left == 0L) break
            val amount = minOf(need.amountMinor, left)
            left -= amount
            after[row.categoryId] = row.allocated + Money(amount, currency)
            before[row.categoryId] = row.allocated
        }
        return AllocatePlan(after, before, wanted, Money(free.amountMinor.coerceAtLeast(0) - left, currency))
    }

    /** «Как в ноябре · 273 000»; null when no empty envelope had money last month. */
    fun lastMonthChip(plan: AllocatePlan, monthPrepositional: String): String? =
        if (plan.isEmpty) null else "Как в $monthPrepositional · ${AllocateEditor.plain(plan.wanted)}"

    /** «Покрыть перерасходы · 2 · 5 300»; null when nothing is in the red. */
    fun coverChip(rows: List<AllocateRow>, currency: CurrencyCode): String? {
        val overspent = rows.mapNotNull { it.heldOverspending }
        if (overspent.isEmpty()) return null
        return "Покрыть перерасходы · ${overspent.size} · ${AllocateEditor.plain(overspent.sum(currency))}"
    }

    /** What the snackbar says after the action. */
    fun doneText(plan: AllocatePlan): String = when {
        plan.isEmpty -> "Свободных денег нет — покрывать нечем"
        plan.added.amountMinor < plan.wanted.amountMinor ->
            "Хватило на ${envelopes(plan.count)} · не хватает ${AllocateEditor.plain(plan.wanted - plan.added)}"
        else -> "Распределено в ${envelopes(plan.count)}"
    }

    private fun envelopes(count: Int): String {
        val word = when {
            count % 100 in 11..14 -> "конвертов"
            count % 10 == 1 -> "конверт"
            count % 10 in 2..4 -> "конверта"
            else -> "конвертов"
        }
        return "$count $word"
    }
}
