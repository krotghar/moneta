package app.moneytracker.feature.budget.state

import app.moneytracker.core.budget.BudgetWarning
import app.moneytracker.core.budget.Figure
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.operation.OperationId
import kotlinx.datetime.YearMonth

/** Names the breakdown lines refer to by id; [operations] covers the operations of the shown month. */
data class BudgetNames(
    val categories: Map<CategoryId, String>,
    val accounts: Map<AccountId, String>,
    val operations: Map<OperationId, OperationNote> = emptyMap(),
)

/** What a breakdown line of an operation is titled with: payee, comment, both accounts of a transfer. */
data class OperationNote(
    val payee: String?,
    val comment: String?,
    val transferFrom: AccountId?,
    val transferTo: AccountId?,
)

/**
 * One envelope row. Before the budget start month (P6) only [allocated] and [activity] are known,
 * so [carryover], [available] and [expected] are null.
 */
data class EnvelopeUi(
    val categoryId: CategoryId,
    val name: String,
    val parentId: CategoryId?,
    val archived: Boolean,
    val isUncategorized: Boolean,
    val carryover: Figure?,
    val allocated: Figure,
    val activity: Figure,
    val available: Figure?,
    val expected: Figure?,
    val isOverspent: Boolean,
    val expectedExceedsAvailable: Boolean,
    /** Material Symbols name and the raw colour of the category, as stored. */
    val icon: String? = null,
    val color: Int? = null,
)

/** A top-level category with its own envelope (if shown) and its subcategories' envelopes. */
data class EnvelopeGroupUi(
    val categoryId: CategoryId,
    val name: String,
    val envelopes: List<EnvelopeUi>,
    /** Without subcategories the group is just its own envelope: the list shows it without a title. */
    val hasSubcategories: Boolean,
)

sealed interface BudgetUiState {
    data object Loading : BudgetUiState

    data class NotConfigured(val missingMainCurrency: Boolean, val missingStartMonth: Boolean) : BudgetUiState

    data class Ready(
        val month: YearMonth,
        val startMonth: YearMonth,
        val mainCurrency: CurrencyCode,
        /** Months before the start are reference only: no free money and no actions. */
        val isBeforeStart: Boolean,
        val free: Figure?,
        /** For the list; the top category's empty envelope is left out here, see [envelopes]. */
        val groups: List<EnvelopeGroupUi>,
        /** Every envelope of the month, including those [groups] hides; for choosing and for breakdowns. */
        val envelopes: List<EnvelopeUi>,
        val warnings: List<BudgetWarning>,
        val names: BudgetNames,
    ) : BudgetUiState {
        val canEdit: Boolean get() = !isBeforeStart
    }
}

sealed interface EnvelopeUiState {
    data object Loading : EnvelopeUiState

    data class NotConfigured(val missingMainCurrency: Boolean, val missingStartMonth: Boolean) : EnvelopeUiState

    data object CategoryNotFound : EnvelopeUiState

    data class Ready(
        val month: YearMonth,
        val mainCurrency: CurrencyCode,
        val isBeforeStart: Boolean,
        val envelope: EnvelopeUi,
        val warnings: List<BudgetWarning>,
        val names: BudgetNames,
    ) : EnvelopeUiState {
        val canEdit: Boolean get() = !isBeforeStart
    }
}
