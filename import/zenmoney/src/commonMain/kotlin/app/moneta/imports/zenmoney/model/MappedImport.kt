package app.moneta.imports.zenmoney.model

import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.recurring.RecurrenceRule
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.time.Instant

data class MappedImport(
    val mainCurrency: CurrencyCode?,
    val accounts: List<MappedAccount>,
    val debtAccountIds: Set<String>,
    val categories: List<MappedCategory>,
    val labels: List<MappedLabel>,
    val payees: List<MappedPayee>,
    val operations: List<MappedOperation>,
    val deletedOperations: List<MappedDeletedOperation>,
    val allocations: List<MappedAllocation>,
    val staleAllocations: List<StaleAllocation> = emptyList(),
    val recurring: List<MappedRecurring>,
    val firstOperationDate: LocalDate?,
    val skips: List<MappedSkip>,
    val warnings: List<ImportWarning>,
)

data class MappedAccount(
    val zenId: String,
    val input: AccountInput,
    val expectedBalance: Money,
    val zenChanged: Instant,
)

data class MappedCategory(
    val zenId: String,
    val parentZenId: String?,
    val name: String,
    val kind: CategoryKind,
    val archived: Boolean,
    val color: Int?,
    val icon: String?,
    val zenChanged: Instant,
)

data class MappedLabel(
    val zenId: String,
    val name: String,
    val archived: Boolean,
    val zenChanged: Instant,
)

data class MappedPayee(
    val ref: PayeeRef,
    val name: String,
    val zenChanged: Instant,
)

sealed interface PayeeRef {
    data class Merchant(val zenId: String) : PayeeRef
    data class Name(val text: String) : PayeeRef
}

sealed interface MappedDetails {
    /** [original] — the amount in the currency of the purchase (`op*` of Zenmoney) when it differs from the account's. */
    data class Expense(
        val accountZenId: String,
        val amountMinor: Long,
        val categoryZenId: String?,
        val payee: PayeeRef?,
        val original: Money? = null,
    ) : MappedDetails

    /** [original] — the amount in the currency of the purchase (`op*` of Zenmoney) when it differs from the account's. */
    data class Income(
        val accountZenId: String,
        val amountMinor: Long,
        val categoryZenId: String?,
        val payee: PayeeRef?,
        val original: Money? = null,
    ) : MappedDetails

    data class Transfer(
        val fromAccountZenId: String,
        val fromAmountMinor: Long,
        val toAccountZenId: String,
        val toAmountMinor: Long,
        val categoryZenId: String?,
    ) : MappedDetails

    data class Debt(
        val accountZenId: String,
        val amountMinor: Long,
        val direction: DebtDirection,
        val counterparty: PayeeRef,
    ) : MappedDetails
}

data class MappedOperation(
    val zenId: String,
    val date: LocalDate,
    val details: MappedDetails,
    val comment: String?,
    val labelZenIds: List<String>,
    val originalPayee: String?,
    val recurringZenId: String?,
    val zenCreated: Instant,
    val zenChanged: Instant,
)

data class MappedDeletedOperation(
    val zenId: String,
    val zenChanged: Instant,
)

data class MappedAllocation(
    val categoryZenId: String,
    val month: YearMonth,
    val amount: Money,
    val externalId: String,
    val zenChanged: Instant,
    /**
     * Set when Zenmoney has nothing entered: the row only clears an allocation imported earlier,
     * otherwise it is skipped with this reason.
     */
    val zeroSkipReason: SkipReason? = null,
    /** Spent in the category between the start of the Zenmoney period and our month; taken off only in the start month. */
    val leadInSpendMinor: Long = 0,
    /** The latest change of the operations behind [leadInSpendMinor]. */
    val leadInChanged: Instant? = null,
    /** What an import before the month shift wrote under [externalId]; such a value is replaced, not kept as a local edit. */
    val unshiftedAmount: Money? = null,
)

/** A key an import before the month shift wrote [amount] under, with no row behind it now: cleared if left untouched. */
data class StaleAllocation(
    val externalId: String,
    val amount: Money,
)

data class MappedRecurring(
    val zenId: String,
    val details: MappedDetails,
    val comment: String?,
    val rule: RecurrenceRule,
    val zenChanged: Instant,
    /** The day after the last occurrence Zenmoney already processed; computed, not part of the LWW comparison. */
    val trackFrom: LocalDate? = null,
)

data class MappedSkip(
    val entity: EntityKind,
    val reason: SkipReason,
)
