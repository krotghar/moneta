package app.moneta.core.budget

import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import kotlinx.datetime.YearMonth

/** What one action wrote: the allocations before and after it. */
data class AllocationEdit(val changes: List<Change>) {
    data class Change(val categoryId: CategoryId, val month: YearMonth, val before: Money, val after: Money)

    val isEmpty: Boolean get() = changes.isEmpty()
}
