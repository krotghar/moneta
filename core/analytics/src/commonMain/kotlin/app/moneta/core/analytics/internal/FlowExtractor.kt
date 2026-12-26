package app.moneta.core.analytics.internal

import app.moneta.core.analytics.AnalyticsFlow
import app.moneta.core.analytics.AnalyticsInput
import app.moneta.core.analytics.AnalyticsWarning
import app.moneta.core.analytics.FlowType
import app.moneta.core.analytics.RecurringMark
import app.moneta.core.budget.RateTable
import app.moneta.core.budget.takesTransferFromFreeMoney
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyConverter
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.isOneTime
import kotlinx.datetime.LocalDate

internal class MainConverter(private val main: CurrencyCode, private val rates: RateTable) {
    fun convert(original: Money, date: LocalDate): Money? {
        if (original.currency == main) return original
        val rate = rates.rateToMain(original.currency, date) ?: return null
        return CurrencyConverter.convert(original, rate, main)
    }
}

/**
 * Repeats the classification of `BudgetCalculator.calculate`: change one, change the other
 * (`BudgetParityTest` catches a divergence).
 *
 * Savings: a transfer from a budget account to an off-budget account other than a loan is an EXPENSE flow with
 * `isSavingsTransfer`, or a SET_ASIDE one when it has no envelope (taken from free money, as in the budget);
 * the way back is an INCOME flow with the same mark (reports subtract it from the savings, it is not income).
 * A transfer to or from a loan is an ordinary expense or income, with or without an envelope.
 */
internal object FlowExtractor {

    class Extracted(val flows: List<AnalyticsFlow>, val warnings: List<AnalyticsWarning>)

    fun extract(input: AnalyticsInput): Extracted {
        val converter = MainConverter(input.mainCurrency, input.rates)
        val accounts = input.accounts.associateBy { it.id }
        val parents = input.categories.associate { it.id to it.parentId }
        // An operation posted from a one-time rule (7.6) is an ordinary one, not a repeating payment.
        val oneTimeRules = input.recurringOperations.filter { it.isOneTime }.mapTo(mutableSetOf()) { it.id }
        val expenseCategories = input.categories.filter { it.kind == CategoryKind.EXPENSE }.map { it.id }.toSet()
        fun isBudget(id: AccountId) = accounts[id]?.inBudget == true
        fun topOf(id: CategoryId): CategoryId {
            var current = id
            var guard = 0
            while (guard++ < MAX_DEPTH) current = parents[current] ?: return current
            return current
        }

        val flows = mutableListOf<AnalyticsFlow>()
        val warnings = mutableListOf<AnalyticsWarning>()

        fun add(
            operation: Operation,
            type: FlowType,
            accountId: AccountId,
            amountMinor: Long,
            categoryId: CategoryId?,
            counter: AccountId? = null,
            payeeId: PayeeId? = null,
            original: Money? = null,
            otherSideMain: Long? = null,
            savings: Boolean = false,
        ) {
            val currency = accounts.getValue(accountId).currency
            val ownMoney = Money(amountMinor, currency)
            val main = if (otherSideMain != null) Money(otherSideMain, input.mainCurrency) else converter.convert(ownMoney, operation.date)
            if (main == null) {
                warnings += AnalyticsWarning.MissingRate(operation.id, operation.date, currency)
                return
            }
            val envelope = categoryId ?: CategoryId.UNCATEGORIZED
            flows += AnalyticsFlow(
                operationId = operation.id,
                date = operation.date,
                kind = operation.details.kind,
                type = type,
                categoryId = envelope,
                topCategoryId = topOf(envelope),
                accountId = accountId,
                counterAccountId = counter,
                payeeId = payeeId,
                tagIds = operation.tagIds,
                comment = operation.comment,
                recurringOperationId = operation.recurringOperationId,
                original = original ?: ownMoney,
                amount = main,
                isSavingsTransfer = savings,
                recurring = operation.recurringOperationId?.takeUnless { it in oneTimeRules }?.let { RecurringMark.RULE },
            )
        }

        for (operation in input.operations.sortedWith(compareBy({ it.date }, { it.meta.createdAt }))) {
            if (operation.date > input.today) continue
            when (val details = operation.details) {
                is OperationDetails.Expense -> if (isBudget(details.accountId)) {
                    add(
                        operation, FlowType.EXPENSE, details.accountId, details.amountMinor, details.categoryId,
                        payeeId = details.payeeId, original = details.original,
                    )
                }
                is OperationDetails.Income -> if (isBudget(details.accountId)) {
                    val refund = details.categoryId in expenseCategories
                    add(
                        operation, if (refund) FlowType.REFUND else FlowType.INCOME, details.accountId,
                        details.amountMinor, details.categoryId, payeeId = details.payeeId, original = details.original,
                    )
                }
                is OperationDetails.Debt -> if (isBudget(details.accountId)) {
                    val given = details.direction == DebtDirection.GIVEN
                    add(
                        operation, if (given) FlowType.EXPENSE else FlowType.INCOME, details.accountId,
                        details.amountMinor, details.categoryId, payeeId = details.counterpartyId,
                    )
                }
                is OperationDetails.Transfer -> {
                    val from = accounts[details.fromAccountId]
                    val to = accounts[details.toAccountId]
                    val fromBudget = from?.inBudget == true
                    val toBudget = to?.inBudget == true
                    if (fromBudget && !toBudget && to != null) {
                        val savings = to.type != AccountType.LOAN
                        add(
                            operation, if (details.categoryId == null && to.takesTransferFromFreeMoney) FlowType.SET_ASIDE else FlowType.EXPENSE,
                            details.fromAccountId, details.fromAmountMinor,
                            details.categoryId, counter = details.toAccountId,
                            otherSideMain = details.toAmountMinor.takeIf { to.currency == input.mainCurrency },
                            savings = savings,
                        )
                    } else if (!fromBudget && toBudget && from != null) {
                        add(
                            operation, FlowType.INCOME, details.toAccountId, details.toAmountMinor,
                            details.categoryId, counter = details.fromAccountId,
                            otherSideMain = details.fromAmountMinor.takeIf { from.currency == input.mainCurrency },
                            savings = from.type != AccountType.LOAN,
                        )
                    }
                }
            }
        }
        return Extracted(flows, warnings)
    }

    private const val MAX_DEPTH = 16
}
