package app.moneta.feature.budget.state

import app.moneta.core.designsystem.component.TreeLine
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.YearMonth

sealed interface AllocateUiState {
    data object Loading : AllocateUiState

    /** Not configured or a month before the start: nothing to allocate, the screen closes. */
    data object Unavailable : AllocateUiState

    data class Ready(
        val month: YearMonth,
        val previousMonth: YearMonth,
        val mainCurrency: CurrencyCode,
        /** `free.total` from the service minus the drafts it does not reflect yet. */
        val free: Money,
        /** In list order, group headers included. */
        val items: List<AllocateItem>,
    ) : AllocateUiState {
        val rows: List<AllocateRow> get() = items.filterIsInstance<AllocateRow>()
    }
}

sealed interface AllocateItem

/**
 * Read-only title of a group whose parent has no row (archived without money or no envelope this month); its tap
 * opens the group's breakdown. [total] — what is allocated in the group, drafts included.
 */
data class AllocateGroupHeader(
    val categoryId: CategoryId,
    val name: String,
    val visual: CategoryVisual,
    val total: Money,
) : AllocateItem

data class AllocateRow(
    val categoryId: CategoryId,
    val name: String,
    val visual: CategoryVisual,
    /** The draft if one is pending, else the service value. */
    val allocated: Money,
    /** Service value. */
    val available: Money,
    /** Spending of the previous month in whole units; null when there was none. */
    val lastMonthSpent: Money?,
    /** What was allocated in the previous month; null when nothing was. */
    val lastMonthAllocated: Money? = null,
    /** What the envelope holds now with the typed amount: [available] moved by the draft. */
    val held: Money = available,
    /** A typed amount the budget does not show yet: the screen must not mistake [allocated] for an outside change. */
    val pending: Boolean = false,
    /** [allocated] is a value typed on this screen at some point: not an outside change, even when it arrives late. */
    val typed: Boolean = false,
    val role: EnvelopeRole = EnvelopeRole.Plain,
    /** Row of a group: the line of the tree is drawn next to it. */
    val treeLine: TreeLine? = null,
    /** Subcategory: covered from the parent's own money; parent: given out to the subcategories; positive; null when none. */
    val covered: Money? = null,
    /** Parent: the overspending of the subcategories that its own money could not cover. */
    val childrenUncovered: Money? = null,
    /** Parent: names of the subcategories its own money covered. */
    val coveredChildren: List<String> = emptyList(),
    /** Parent of a group with subcategories: what is allocated in the whole group, drafts included. */
    val groupTotal: Money? = null,
    /** The category is archived: shown while it holds money, but a quick action puts nothing new into it. */
    val archived: Boolean = false,
) : AllocateItem {
    /** How much is missing to bring [available] back to zero; null unless it is negative. */
    val overspending: Money? get() = if (available.amountMinor < 0) -available else null

    /** How much is missing to bring [held] back to zero; null unless it is negative. */
    val heldOverspending: Money? get() = if (held.amountMinor < 0) -held else null
}
