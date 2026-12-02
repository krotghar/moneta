package app.moneytracker.core.analytics

import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.core.model.payee.PayeeId
import app.moneytracker.core.model.recurring.RecurringOperationId
import app.moneytracker.core.model.tag.TagId
import kotlinx.datetime.LocalDate

/** EXPENSE — outflow of an envelope; REFUND — income into an expense category (reduces that envelope); INCOME — inflow to free money. */
enum class FlowType { EXPENSE, REFUND, INCOME }

/** RULE — the operation came from a recurring rule; DETECTED — it is a payment of a detected pattern. */
enum class RecurringMark { RULE, DETECTED }

/**
 * One budget operation as analytics sees it, in the main currency.
 *
 * [isSavingsTransfer] marks transfers between a budget account and an off-budget account other than a loan:
 * an EXPENSE flow is money moved into savings, an INCOME flow is money brought back from savings (it is not income).
 */
data class AnalyticsFlow(
    val operationId: OperationId,
    val date: LocalDate,
    val kind: OperationKind,
    val type: FlowType,
    /** The envelope; [CategoryId.UNCATEGORIZED] when the operation has none. */
    val categoryId: CategoryId,
    val topCategoryId: CategoryId,
    /** The budget account. */
    val accountId: AccountId,
    /** The other side of a transfer. */
    val counterAccountId: AccountId?,
    val payeeId: PayeeId?,
    val tagIds: Set<TagId>,
    val comment: String?,
    val recurringOperationId: RecurringOperationId?,
    /** In the account currency, or the purchase currency when the operation has an original amount. */
    val original: Money,
    /** Main currency, always positive. */
    val amount: Money,
    val isSavingsTransfer: Boolean,
    val recurring: RecurringMark?,
)

internal fun AnalyticsFlow.signedExpense(): Long = when (type) {
    FlowType.EXPENSE -> amount.amountMinor
    FlowType.REFUND -> -amount.amountMinor
    FlowType.INCOME -> 0L
}

/** An amount that is left out of the figures. */
sealed interface AnalyticsWarning {
    val currency: CurrencyCode

    data class MissingRate(
        val operationId: OperationId,
        val date: LocalDate,
        override val currency: CurrencyCode,
    ) : AnalyticsWarning

    data class MissingBalanceRate(
        val accountId: AccountId,
        val date: LocalDate,
        override val currency: CurrencyCode,
    ) : AnalyticsWarning
}
