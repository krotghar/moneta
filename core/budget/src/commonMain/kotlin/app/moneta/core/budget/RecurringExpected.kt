package app.moneta.core.budget

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth

/**
 * A transfer from a budget account to this one without an envelope is taken from free money. A loan repayment is not:
 * it stays spending of «Без категории».
 */
val Account.takesTransferFromFreeMoney: Boolean get() = !inBudget && type != AccountType.LOAN

/**
 * One side of an operation that moves budget money: [accountId] is the budget account, [amountMinor] is in its
 * currency, [mainAmountMinor] is the exact amount in the main currency when the other side of a transfer has it.
 */
internal class BudgetFlow(
    val accountId: AccountId,
    val amountMinor: Long,
    val categoryId: CategoryId?,
    val mainAmountMinor: Long?,
    /** A transfer taken from free money, see [takesTransferFromFreeMoney]. */
    val fromFree: Boolean = false,
)

/**
 * The one classification of what moves budget money, used by [BudgetCalculator.calculate] for the operations and
 * by the planned ones (the expected incomes and the expected recurring expenses).
 */
internal class BudgetFlowRules(
    accounts: List<Account>,
    private val mainCurrency: CurrencyCode?,
    private val expenseCategories: Set<CategoryId>,
) {
    private val accounts = accounts.associateBy { it.id }

    private fun isBudget(id: AccountId) = accounts[id]?.inBudget == true

    private fun mainAmountOf(id: AccountId, amountMinor: Long): Long? =
        if (mainCurrency != null && accounts[id]?.currency == mainCurrency) amountMinor else null

    /** What flows into free money: an income not for an expense category, a received debt, tracking to budget. */
    fun inflowOf(details: OperationDetails): BudgetFlow? = when (details) {
        is OperationDetails.Income ->
            if (isBudget(details.accountId) && details.categoryId !in expenseCategories) {
                BudgetFlow(details.accountId, details.amountMinor, details.categoryId, null)
            } else {
                null
            }
        is OperationDetails.Debt ->
            if (isBudget(details.accountId) && details.direction == DebtDirection.RECEIVED) {
                BudgetFlow(details.accountId, details.amountMinor, null, null)
            } else {
                null
            }
        is OperationDetails.Transfer ->
            if (!isBudget(details.fromAccountId) && isBudget(details.toAccountId)) {
                BudgetFlow(
                    details.toAccountId, details.toAmountMinor, details.categoryId,
                    mainAmountOf(details.fromAccountId, details.fromAmountMinor),
                )
            } else {
                null
            }
        is OperationDetails.Expense -> null
    }

    /** A refund (P8): an income with an expense category goes to that envelope, not to free money. */
    fun refundOf(details: OperationDetails): BudgetFlow? =
        if (details is OperationDetails.Income && isBudget(details.accountId) && details.categoryId in expenseCategories) {
            BudgetFlow(details.accountId, details.amountMinor, details.categoryId, null)
        } else {
            null
        }

    /** What flows out of the budget: an expense, a given debt, budget to tracking ([BudgetFlow.fromFree]). */
    fun outflowOf(details: OperationDetails): BudgetFlow? = when (details) {
        is OperationDetails.Expense ->
            if (isBudget(details.accountId)) BudgetFlow(details.accountId, details.amountMinor, details.categoryId, null) else null
        is OperationDetails.Debt ->
            if (isBudget(details.accountId) && details.direction == DebtDirection.GIVEN) {
                BudgetFlow(details.accountId, details.amountMinor, details.categoryId, null)
            } else {
                null
            }
        is OperationDetails.Transfer ->
            if (isBudget(details.fromAccountId) && !isBudget(details.toAccountId)) {
                BudgetFlow(
                    details.fromAccountId, details.fromAmountMinor, details.categoryId,
                    mainAmountOf(details.toAccountId, details.toAmountMinor),
                    fromFree = details.categoryId == null && accounts[details.toAccountId]?.takesTransferFromFreeMoney == true,
                )
            } else {
                null
            }
        is OperationDetails.Income -> null
    }
}

/**
 * The expected recurring expenses of the envelopes (P4): planned occurrences, never counted. A month shows the
 * occurrences dated in it; the current month also shows the overdue ones of earlier months that are still not
 * posted or skipped; past months show nothing.
 */
class PlannerExpectedRecurring(
    private val planner: RecurringPlanner,
    private val accounts: AccountRepository,
) : ExpectedRecurringSource {

    override fun observeExpected(month: YearMonth): Flow<List<ExpectedRecurring>> =
        combine(planner.observe { month.lastDay }, accounts.observeAccounts(includeArchived = true)) { view, accountList ->
            val current = view.today.yearMonth
            if (month < current) return@combine emptyList()
            val rules = BudgetFlowRules(accountList, mainCurrency = null, expenseCategories = emptySet())
            val currencyOf = accountList.associate { it.id to it.currency }
            view.expected.mapNotNull { occurrence ->
                if (month != current && occurrence.date < month.firstDay) return@mapNotNull null
                val flow = rules.outflowOf(occurrence.rule.details)?.takeUnless { it.fromFree } ?: return@mapNotNull null
                val currency = currencyOf[flow.accountId] ?: return@mapNotNull null
                ExpectedRecurring(
                    recurringOperationId = occurrence.rule.id,
                    categoryId = flow.categoryId ?: CategoryId.UNCATEGORIZED,
                    date = occurrence.date,
                    amount = Money(flow.amountMinor, currency),
                )
            }
        }
}
