package app.moneytracker.core.analytics

import app.moneytracker.core.budget.RateTable
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.budget.BudgetAllocation
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.recurring.RecurringOperation
import app.moneytracker.core.model.common.TodaySource
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.recurring.RecurringPatternKey
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.BudgetRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.model.repository.HiddenRecurringPatternRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.RecurringOperationRepository
import app.moneytracker.core.model.repository.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

sealed interface AnalyticsState {
    /** The main currency is not chosen yet. */
    data object NotConfigured : AnalyticsState

    data class Ready(val book: AnalyticsBook) : AnalyticsState
}

/**
 * Collects the analytics book from the repositories and builds it again when the data or the day changes.
 * The UI combines the book with the chosen period (`book.summary(period)` or one report).
 * The "count in savings" flag is changed with `AccountRepository.updateCountInSavings`, not here.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsService(
    private val settings: SettingsRepository,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val operations: OperationRepository,
    private val budget: BudgetRepository,
    private val recurring: RecurringOperationRepository,
    private val hidden: HiddenRecurringPatternRepository,
    private val rates: ExchangeRateRepository,
    private val today: TodaySource,
    private val computeDispatcher: CoroutineDispatcher,
) {
    fun observeBook(): Flow<AnalyticsState> =
        settings.observeBudgetSettings().distinctUntilChanged().flatMapLatest { budgetSettings ->
            val main = budgetSettings.mainCurrency
            if (main == null) flowOf(AnalyticsState.NotConfigured) else observeConfigured(main, budgetSettings.startMonth)
        }

    private fun observeConfigured(main: CurrencyCode, startMonth: YearMonth?): Flow<AnalyticsState> {
        val accountsFlow = accounts.observeAccounts(includeArchived = true)
        val ratesFlow = accountsFlow
            .map { list -> list.map { it.currency }.filter { it != main }.toSet() }
            .distinctUntilChanged()
            .flatMapLatest { currencies -> observeRates(currencies, main) }
        val inputOnDay = combine(
            accountsFlow,
            categories.observeCategories(includeArchived = true),
            operations.observeOperations(),
            budget.observeAllocations(ALLOCATIONS_FROM, ALLOCATIONS_TO),
            recurring.observeRecurringOperations(),
            hidden.observeHidden(),
            ratesFlow,
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val input = { day: LocalDate ->
                AnalyticsInput(
                    mainCurrency = main,
                    budgetStartMonth = startMonth,
                    accounts = values[0] as List<Account>,
                    categories = values[1] as List<Category>,
                    operations = values[2] as List<Operation>,
                    allocations = values[3] as List<BudgetAllocation>,
                    recurringOperations = values[4] as List<RecurringOperation>,
                    hiddenPatterns = values[5] as Set<RecurringPatternKey>,
                    rates = RateTable(values[6] as List<ExchangeRate>, main),
                    today = day,
                )
            }
            input
        }
        return combine(inputOnDay, today.observeToday()) { input, day ->
            AnalyticsState.Ready(AnalyticsBook.build(input(day))) as AnalyticsState
        }.flowOn(computeDispatcher)
    }

    private fun observeRates(currencies: Set<CurrencyCode>, main: CurrencyCode): Flow<List<ExchangeRate>> {
        if (currencies.isEmpty()) return flowOf(emptyList())
        val flows = currencies.flatMap { currency ->
            listOf(
                rates.observeRates(currency, main, RATES_FROM, RATES_TO),
                rates.observeRates(main, currency, RATES_FROM, RATES_TO),
            )
        }
        return combine(flows) { lists -> lists.flatMap { it } }
    }

    /** The user marked a detected subscription as "not recurring". */
    suspend fun hidePattern(key: RecurringPatternKey) = hidden.hide(key)

    suspend fun unhidePattern(key: RecurringPatternKey) = hidden.unhide(key)

    private companion object {
        val RATES_FROM = LocalDate(1900, 1, 1)
        val RATES_TO = LocalDate(2999, 12, 31)
        val ALLOCATIONS_FROM = YearMonth(1900, 1)
        val ALLOCATIONS_TO = YearMonth(2999, 12)
    }
}
