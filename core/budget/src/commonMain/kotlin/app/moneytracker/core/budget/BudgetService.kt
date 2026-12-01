package app.moneytracker.core.budget

import app.moneytracker.core.model.budget.AllocationChange
import app.moneytracker.core.model.budget.BudgetSettings
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.common.TodaySource
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.BudgetRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

sealed interface BudgetSnapshot {
    data class NotConfigured(val missingMainCurrency: Boolean, val missingStartMonth: Boolean) : BudgetSnapshot
    data class Ready(val month: BudgetMonth, val expectedIncome: ExpectedIncome = ExpectedIncome.NONE) : BudgetSnapshot
}

/**
 * Reads the budget from the user's input and changes it only by explicit actions:
 * nothing is allocated automatically.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BudgetService(
    private val settings: SettingsRepository,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val operations: OperationRepository,
    private val budget: BudgetRepository,
    private val rates: ExchangeRateRepository,
    private val expectedRecurring: ExpectedRecurringSource,
    private val today: TodaySource,
    private val computeDispatcher: CoroutineDispatcher,
) {
    fun observeMonth(month: YearMonth): Flow<BudgetSnapshot> =
        settings.observeBudgetSettings().distinctUntilChanged().flatMapLatest { budgetSettings ->
            val mainCurrency = budgetSettings.mainCurrency
            val startMonth = budgetSettings.startMonth
            if (mainCurrency == null || startMonth == null) {
                flowOf(BudgetSnapshot.NotConfigured(mainCurrency == null, startMonth == null))
            } else {
                observeConfigured(mainCurrency, startMonth, month)
            }
        }

    private fun observeConfigured(mainCurrency: CurrencyCode, startMonth: YearMonth, month: YearMonth): Flow<BudgetSnapshot> {
        val accountsFlow = accounts.observeAccounts(includeArchived = true)
        val ratesFlow = accountsFlow
            .map { list -> list.map { it.currency }.filter { it != mainCurrency }.toSet() }
            .distinctUntilChanged()
            .flatMapLatest { currencies -> observeRates(currencies, mainCurrency) }
        val inputOnDay = combine(
            accountsFlow,
            categories.observeCategories(includeArchived = true),
            operations.observeOperations(),
            budget.observeAllocations(ALLOCATIONS_FROM, ALLOCATIONS_TO),
            ratesFlow,
        ) { accountList, categoryList, operationList, allocationList, rateList ->
            { day: LocalDate ->
                BudgetInput(
                    mainCurrency = mainCurrency,
                    startMonth = startMonth,
                    accounts = accountList,
                    categories = categoryList,
                    operations = operationList,
                    allocations = allocationList,
                    rates = RateTable(rateList, mainCurrency),
                    today = day,
                )
            }
        }
        return combine(inputOnDay, today.observeToday(), expectedRecurring.observeExpected(month)) { input, day, expected ->
            val built = input(day)
            val ledger = BudgetCalculator.calculate(built, month)
            BudgetSnapshot.Ready(ledger.month(month, expected), ExpectedIncomeCalculator.calculate(built, month)) as BudgetSnapshot
        }.flowOn(computeDispatcher)
    }

    private fun observeRates(currencies: Set<CurrencyCode>, mainCurrency: CurrencyCode): Flow<List<ExchangeRate>> {
        if (currencies.isEmpty()) return flowOf(emptyList())
        val flows = currencies.flatMap { currency ->
            listOf(
                rates.observeRates(currency, mainCurrency, RATES_FROM, RATES_TO),
                rates.observeRates(mainCurrency, currency, RATES_FROM, RATES_TO),
            )
        }
        return combine(flows) { lists -> lists.flatMap { it } }
    }

    /** Sets the allocated amount of the envelope as typed by the user. */
    suspend fun setAllocated(categoryId: CategoryId, month: YearMonth, amount: Money) {
        val config = requireConfigured(month)
        requireMainCurrency(amount, config)
        budget.setAllocations(listOf(AllocationChange(categoryId, month, amount)))
    }

    private suspend fun requireConfigured(month: YearMonth): Configured {
        val current: BudgetSettings = settings.observeBudgetSettings().first()
        val mainCurrency = current.mainCurrency
            ?: throw DomainException.InvalidInput("Main currency is not set")
        val startMonth = current.startMonth
            ?: throw DomainException.InvalidInput("Budget start month is not set")
        if (month < startMonth) {
            throw DomainException.InvalidInput("Month $month is before the budget start $startMonth")
        }
        return Configured(mainCurrency)
    }

    private fun requireMainCurrency(amount: Money, config: Configured) {
        if (amount.currency != config.mainCurrency) {
            throw DomainException.InvalidInput("Envelopes are in ${config.mainCurrency}, got ${amount.currency}")
        }
    }

    private class Configured(val mainCurrency: CurrencyCode)

    private companion object {
        val RATES_FROM = LocalDate(1900, 1, 1)
        val RATES_TO = LocalDate(2999, 12, 31)
        val ALLOCATIONS_FROM = YearMonth(1900, 1)
        val ALLOCATIONS_TO = YearMonth(2999, 12)
    }
}
