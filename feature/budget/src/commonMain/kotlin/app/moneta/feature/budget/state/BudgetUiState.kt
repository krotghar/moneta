package app.moneta.feature.budget.state

import app.moneta.core.budget.BudgetWarning
import app.moneta.core.budget.Figure
import app.moneta.core.designsystem.component.TagLabel
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

/** Names the breakdown lines refer to by id; [operations] covers the operations of the shown month and the expected incomes. */
data class BudgetNames(
    val categories: Map<CategoryId, String>,
    val accounts: Map<AccountId, String>,
    val operations: Map<OperationId, OperationNote> = emptyMap(),
    /** Recurring rules by id: the names of their expected lines. */
    val recurring: Map<RecurringOperationId, OperationNote> = emptyMap(),
    /** The signs of the categories, for the rows of operations. */
    val visuals: Map<CategoryId, CategoryVisual> = emptyMap(),
)

/** What a breakdown line of an operation is titled with: payee, comment, both accounts of a transfer; and its original amount. */
data class OperationNote(
    val payee: String?,
    val comment: String?,
    val transferFrom: AccountId?,
    val transferTo: AccountId?,
    /** The amount in the currency of the purchase, when it differs from the account currency. */
    val purchase: Money? = null,
    /** The budget account of a recurring rule (an operation's account is known from its line). */
    val accountId: AccountId? = null,
    /** Posted from a repeating rule. */
    val recurring: Boolean = false,
    val reconciled: Boolean = false,
    val tags: List<TagLabel> = emptyList(),
)

/** Place of an envelope in the tree of 6.9: a category without subcategories, the group's own envelope or a subcategory. */
enum class EnvelopeRole { Plain, Pool, Child }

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
    /** What the category avatar draws: a subcategory follows its parent. */
    val visual: CategoryVisual,
    val role: EnvelopeRole = EnvelopeRole.Plain,
    /** Name of the parent category for [EnvelopeRole.Pool] and [EnvelopeRole.Child]. */
    val groupName: String? = null,
    /** Group coverage (child: plus, own envelope: minus); null before the budget start. */
    val covered: Figure? = null,
    /** Child: what the group's own envelope has left after coverage. */
    val groupReserve: Money? = null,
    val expectedNeedsGroup: Boolean = false,
) {
    /**
     * «Без категории» is no envelope (8.6): its spending is sorted out by categorizing the operations. It is listed, and is an
     * end of a move, only while it holds money of its own — allocated this month or carried over — so that money stays in view.
     */
    val isListed: Boolean
        get() = !isUncategorized || !allocated.total.isZero || (available?.total?.amountMinor ?: 0L) > 0L
}

/** A top-level category: its subcategories' envelopes in [envelopes] and the parent's own money in [own]. */
data class EnvelopeGroupUi(
    val categoryId: CategoryId,
    val name: String,
    val envelopes: List<EnvelopeUi>,
    /** Without subcategories the group is just its own envelope: the list shows it without a title. */
    val hasSubcategories: Boolean,
    /** The parent's avatar. */
    val visual: CategoryVisual,
    /** The group's own envelope plus all subcategories; null before the budget start. */
    val available: Money?,
    val allocated: Money,
    /** Spending of the whole group, positive. */
    val spent: Money,
    /** How much of the subcategories' overspending the own envelope covered. */
    val coveredTotal: Money,
    /** Subcategories that stay below zero after coverage. */
    val uncovered: List<EnvelopeUi>,
    /** The sum of [uncovered] minuses, positive. */
    val uncoveredTotal: Money,
    /** The parent's own money; never among [envelopes] of a group with subcategories. */
    val own: EnvelopeUi? = null,
)

/**
 * Reference line under «Свободные»: incomes expected up to the end of the month; never part of the budget (P14) and,
 * since 8.6, never said to cover anything: money that is not there yet is not budgeted.
 */
data class ExpectedIncomeUi(
    /** Main currency. */
    val total: Money,
    /** By date. */
    val rows: List<ExpectedRowUi>,
)

/** Operations without a category to sort out, from the budget start through today (8.6). */
data class UncategorizedUi(
    val count: Int,
    /** Spent past the envelopes, positive, main currency. */
    val total: Money,
)

data class ExpectedRowUi(
    /** The operation of the row; `null` for an occurrence of a recurring rule, see [recurringId]. */
    val operationId: OperationId?,
    val title: String,
    val subtitle: String,
    val icon: String,
    val date: LocalDate,
    /** As received, in the account currency. */
    val amount: Money,
    /** `false` when [title] is a payee or a comment: it is shown as it is, not lowered in the middle of a sentence. */
    val titleIsPhrase: Boolean = true,
    /** The rule of an awaited occurrence: the row opens «Провести» for [recurringId] and [date]. */
    val recurringId: RecurringOperationId? = null,
    /** An occurrence dated today or earlier that is not posted yet: «просрочена». */
    val overdue: Boolean = false,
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
        /** For the list; the parent's own envelope is not in the list, see [EnvelopeGroupUi.own]. */
        val groups: List<EnvelopeGroupUi>,
        /** Every envelope of the month, including those [groups] hides; for choosing and for breakdowns. */
        val envelopes: List<EnvelopeUi>,
        val warnings: List<BudgetWarning>,
        val names: BudgetNames,
        val expected: ExpectedIncomeUi? = null,
        /** Envelopes below zero after the group coverage, without «Без категории»; empty before the start. */
        val overspent: List<EnvelopeUi> = emptyList(),
        /** `null` when there is nothing to sort out. */
        val uncategorized: UncategorizedUi? = null,
        /**
         * [groups] with the categories that have figures only in [past] as empty envelopes; empty when there are none.
         */
        val pastGroups: List<EnvelopeGroupUi> = emptyList(),
        /** The three months before [month], the oldest first. */
        val past: List<PastMonth> = emptyList(),
        val today: LocalDate? = null,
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
