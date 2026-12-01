package app.moneytracker.feature.budget.state

import app.moneytracker.core.budget.BudgetMonth
import app.moneytracker.core.budget.BudgetSnapshot
import app.moneytracker.core.designsystem.format.roundToWholeUnits
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.money.sum
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth

internal object AllocateUiMapper {

    fun allocate(
        current: BudgetSnapshot,
        previous: BudgetSnapshot,
        categories: List<Category>,
        drafts: Map<CategoryId, Money>,
        pinned: Set<CategoryId> = emptySet(),
        typed: Map<CategoryId, Set<Money>> = emptyMap(),
    ): AllocateUiState {
        val month = (current as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active ?: return AllocateUiState.Unavailable
        val budget = BudgetUiMapper.budget(current, categories, emptyList()) as? BudgetUiState.Ready
            ?: return AllocateUiState.Unavailable
        val currency = month.mainCurrency
        val spent = lastMonthSpending(previous, currency)

        var shift = Money.zero(currency)
        val kept = pinned + drafts.keys
        val items = budget.groups.flatMap { group ->
            // The parent's empty envelope is hidden from the list, but not under the focus or with a draft.
            val hidden = budget.envelopes.firstOrNull { it.categoryId == group.categoryId }
                ?.takeIf { group.hasSubcategories && it.categoryId in kept && group.envelopes.none { shown -> shown.categoryId == it.categoryId } }
            val rows = (listOfNotNull(hidden) + group.envelopes).map { envelope ->
                val service = envelope.allocated.total
                val draft = drafts[envelope.categoryId]?.takeIf { it != service }
                if (draft != null) shift += draft - service
                AllocateRow(
                    categoryId = envelope.categoryId,
                    name = envelope.name,
                    icon = envelope.icon,
                    color = envelope.color,
                    allocated = draft ?: service,
                    available = envelope.available?.total ?: Money.zero(currency),
                    lastMonthSpent = spent[envelope.categoryId],
                    pending = draft != null,
                    typed = (draft ?: service) in typed[envelope.categoryId].orEmpty(),
                )
            }
            if (group.hasSubcategories) listOf(AllocateGroupHeader(group.categoryId, group.name)) + rows else rows
        }
        return AllocateUiState.Ready(
            month = month.month,
            previousMonth = month.month.minusMonth(),
            mainCurrency = currency,
            free = month.free.total - shift,
            items = items,
        )
    }

    /** Spending only (refunds are not subtracted), rounded to whole units; envelopes without spending are absent. */
    private fun lastMonthSpending(previous: BudgetSnapshot, currency: CurrencyCode): Map<CategoryId, Money> {
        val month = (previous as? BudgetSnapshot.Ready)?.month ?: return emptyMap()
        val activities = when (month) {
            is BudgetMonth.Active -> month.envelopes.map { it.categoryId to it.activity }
            is BudgetMonth.BeforeStart -> month.envelopes.map { it.categoryId to it.activity }
        }
        return buildMap {
            for ((categoryId, activity) in activities) {
                val spent = -activity.lines.map { it.amount }.filter { it.amountMinor < 0 }.sum(currency)
                val whole = Money(roundToWholeUnits(spent.amountMinor, currency), currency)
                if (!whole.isZero) put(categoryId, whole)
            }
        }
    }
}
