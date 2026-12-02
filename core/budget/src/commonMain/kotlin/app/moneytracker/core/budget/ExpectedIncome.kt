package app.moneytracker.core.budget

import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.money.sum
import app.moneytracker.core.model.operation.DebtDirection
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import kotlinx.datetime.YearMonth

/** Planned inflows to free money dated after today up to the end of the month: reference only, never counted (P14). */
data class ExpectedIncome(val items: List<ExpectedInflow>, val total: Money?) {
    companion object {
        val NONE = ExpectedIncome(emptyList(), null)
    }
}

/** [line] — the inflow as free money would get it on its date (main currency); [operation] — its source, for names. */
data class ExpectedInflow(val operation: Operation, val line: BreakdownLine.OperationLine)

/**
 * Repeats the classification of inflows from [BudgetCalculator.calculate]: change one, change the other.
 * Only reads the input; the budget figures never include what is found here.
 */
object ExpectedIncomeCalculator {

    fun calculate(input: BudgetInput, month: YearMonth): ExpectedIncome {
        val last = month.lastDay
        if (last <= input.today) return ExpectedIncome.NONE
        val converter = Converter(input.mainCurrency, input.rates)
        val accounts = input.accounts.associateBy { it.id }
        val expenseCategories = input.categories.filter { it.kind == CategoryKind.EXPENSE }.map { it.id }.toSet()
        fun isBudget(id: AccountId) = accounts[id]?.inBudget == true

        val items = mutableListOf<ExpectedInflow>()
        for (operation in input.operations.sortedBy { it.date }) {
            if (operation.date <= input.today || operation.date > last) continue
            val inflow = when (val details = operation.details) {
                is OperationDetails.Income ->
                    if (isBudget(details.accountId) && details.categoryId !in expenseCategories) {
                        Inflow(details.accountId, details.amountMinor, details.categoryId, null)
                    } else {
                        null
                    }
                is OperationDetails.Debt ->
                    if (isBudget(details.accountId) && details.direction == DebtDirection.RECEIVED) {
                        Inflow(details.accountId, details.amountMinor, null, null)
                    } else {
                        null
                    }
                is OperationDetails.Transfer ->
                    if (!isBudget(details.fromAccountId) && isBudget(details.toAccountId)) {
                        val fromMain = accounts[details.fromAccountId]?.currency == input.mainCurrency
                        Inflow(
                            details.toAccountId, details.toAmountMinor, details.categoryId,
                            if (fromMain) details.fromAmountMinor else null,
                        )
                    } else {
                        null
                    }
                is OperationDetails.Expense -> null
            } ?: continue
            val original = Money(inflow.amountMinor, accounts.getValue(inflow.accountId).currency)
            val converted = if (inflow.mainAmountMinor != null) {
                Conversion(Money(inflow.mainAmountMinor, input.mainCurrency), null)
            } else {
                converter.convert(original, operation.date)
            } ?: continue
            items += ExpectedInflow(
                operation,
                BreakdownLine.OperationLine(
                    operationId = operation.id,
                    date = operation.date,
                    kind = operation.details.kind,
                    accountId = inflow.accountId,
                    categoryId = inflow.categoryId,
                    original = original,
                    rate = converted.rate,
                    amount = converted.money,
                ),
            )
        }
        if (items.isEmpty()) return ExpectedIncome.NONE
        val ordered = items.sortedWith(compareBy<ExpectedInflow> { it.line.date }.thenByDescending { it.line.amount.amountMinor })
        return ExpectedIncome(ordered, items.map { it.line.amount }.sum(input.mainCurrency))
    }

    private class Inflow(val accountId: AccountId, val amountMinor: Long, val categoryId: CategoryId?, val mainAmountMinor: Long?)
}
