package app.moneta.core.analytics

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.tag.TagId
import kotlinx.datetime.LocalDate

/**
 * EXPENSE — outflow of an envelope; REFUND — income into an expense category (reduces that envelope); INCOME — inflow
 * to free money; SET_ASIDE — moved into savings straight from free money: no envelope, so no spending of any category.
 */
enum class FlowType { EXPENSE, REFUND, INCOME, SET_ASIDE }

/** RULE — the operation came from a recurring rule; DETECTED — it is a payment of a detected pattern. */
enum class RecurringMark { RULE, DETECTED }

/**
 * One budget operation as analytics sees it, in the main currency.
 *
 * [isSavingsTransfer] marks transfers between a budget account and an off-budget account other than a loan:
 * an EXPENSE or SET_ASIDE flow is money moved into savings, an INCOME flow is money brought back from savings (it is
 * not income).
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
    FlowType.INCOME, FlowType.SET_ASIDE -> 0L
}

internal val AnalyticsFlow.isEnvelopeFlow: Boolean get() = type == FlowType.EXPENSE || type == FlowType.REFUND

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
