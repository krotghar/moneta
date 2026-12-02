package app.moneta.core.analytics

import app.moneta.core.budget.RateTable
import app.moneta.core.model.account.Account
import app.moneta.core.model.budget.BudgetAllocation
import app.moneta.core.model.category.Category
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringPatternKey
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
