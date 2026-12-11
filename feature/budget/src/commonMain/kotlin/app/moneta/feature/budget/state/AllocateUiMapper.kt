package app.moneta.feature.budget.state

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.designsystem.component.TreeLine
import app.moneta.core.designsystem.format.roundToWholeUnits
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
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
        val allocatedBefore = lastMonthAllocations(previous)

        var shift = Money.zero(currency)
        val kept = pinned + drafts.keys
        val items = budget.groups.flatMap { group ->
            // An archived envelope without money is not shown, unless it is under the focus or has a draft.
            val children = group.envelopes.filter { it.categoryId != group.categoryId && (!it.isHiddenArchived() || it.categoryId in kept) }
            val own = budget.envelopes.firstOrNull { it.categoryId == group.categoryId }
            // The own envelope of a group is always shown, the money is allocated here; but not an archived one without money.
            val parent = own?.takeIf { group.hasSubcategories && (!it.isHiddenArchived() || it.categoryId in kept) }
            val shown = if (group.hasSubcategories) {
                listOfNotNull(parent) + children
            } else {
                group.envelopes.filter { !it.isHiddenArchived() || it.categoryId in kept }
            }
            val rows = shown.map { envelope ->
                val service = envelope.allocated.total
                val draft = drafts[envelope.categoryId]?.takeIf { it != service }
                if (draft != null) shift += draft - service
                val covered = envelope.covered?.total
                AllocateRow(
                    categoryId = envelope.categoryId,
                    name = envelope.name,
                    visual = envelope.visual,
                    allocated = draft ?: service,
                    available = envelope.available?.total ?: Money.zero(currency),
                    lastMonthSpent = spent[envelope.categoryId],
                    lastMonthAllocated = allocatedBefore[envelope.categoryId],
                    held = (envelope.available?.total ?: Money.zero(currency)) + ((draft ?: service) - service),
                    pending = draft != null,
                    archived = envelope.archived,
                    typed = (draft ?: service) in typed[envelope.categoryId].orEmpty(),
                    role = envelope.role,
                    treeLine = if (group.hasSubcategories && envelope.role == EnvelopeRole.Child) {
                        if (envelope.categoryId == children.last().categoryId) TreeLine.Last else TreeLine.Middle
                    } else {
                        null
                    },
                    covered = covered?.let { if (envelope.role == EnvelopeRole.Pool) -it else it }?.takeIf { it.amountMinor > 0 },
                    childrenUncovered = if (envelope.role == EnvelopeRole.Pool) {
                        group.uncoveredTotal.takeIf { !it.isZero }
                    } else {
                        null
                    },
                    coveredChildren = if (envelope.role == EnvelopeRole.Pool) {
                        envelope.covered?.lines.orEmpty().filterIsInstance<BreakdownLine.CoveredChildLine>()
                            .mapNotNull { line -> budget.envelopes.firstOrNull { it.categoryId == line.childId }?.name }
                    } else {
                        emptyList()
                    },
                )
            }
            val total = rows.map { it.allocated }.sum(currency)
            if (rows.isEmpty()) {
                emptyList()
            } else if (parent != null) {
                rows.map { if (it.categoryId == parent.categoryId) it.copy(groupTotal = total) else it }
            } else if (group.hasSubcategories) {
                listOf(AllocateGroupHeader(group.categoryId, group.name, group.visual, total)) + rows
            } else {
                rows
            }
        }
        return AllocateUiState.Ready(
            month = month.month,
            previousMonth = month.month.minusMonth(),
            mainCurrency = currency,
            free = month.free.total - shift,
            items = items,
        )
    }

    /** Money put into envelopes in the previous month; taking money out is not repeated. Nothing before the start. */
    fun lastMonthAllocations(previous: BudgetSnapshot): Map<CategoryId, Money> {
        val month = (previous as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active ?: return emptyMap()
        return month.envelopes.map { it.categoryId to it.allocated.total }.filter { it.second.amountMinor > 0 }.toMap()
    }

    /** Spending only (refunds are not subtracted), rounded to whole units; envelopes without spending are absent. */
    fun lastMonthSpending(previous: BudgetSnapshot, currency: CurrencyCode): Map<CategoryId, Money> {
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
