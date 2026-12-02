package app.moneytracker.core.analytics

import app.moneytracker.core.budget.RateTable
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.budget.BudgetAllocation
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.recurring.RecurringOperation
import app.moneytracker.core.model.recurring.RecurringPatternKey
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

/** Everything the analytics book is built from; nothing is stored. */
data class AnalyticsInput(
    val mainCurrency: CurrencyCode,
    val budgetStartMonth: YearMonth?,
    val accounts: List<Account>,
    val categories: List<Category>,
    val operations: List<Operation>,
    val allocations: List<BudgetAllocation>,
    val recurringOperations: List<RecurringOperation>,
    val hiddenPatterns: Set<RecurringPatternKey>,
    val rates: RateTable,
    val today: LocalDate,
)
