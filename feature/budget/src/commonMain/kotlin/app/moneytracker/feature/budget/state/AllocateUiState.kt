package app.moneytracker.feature.budget.state

import app.moneytracker.core.designsystem.mapping.CategoryVisual
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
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

/** Title of a group with subcategories; its tap opens the parent envelope. */
data class AllocateGroupHeader(val categoryId: CategoryId, val name: String) : AllocateItem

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
    /** A typed amount the budget does not show yet: the screen must not mistake [allocated] for an outside change. */
    val pending: Boolean = false,
    /** [allocated] is a value typed on this screen at some point: not an outside change, even when it arrives late. */
    val typed: Boolean = false,
) : AllocateItem {
    /** How much is missing to bring [available] back to zero; null unless it is negative. */
    val overspending: Money? get() = if (available.amountMinor < 0) -available else null
}
