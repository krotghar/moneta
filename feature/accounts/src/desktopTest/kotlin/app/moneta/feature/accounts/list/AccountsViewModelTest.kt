package app.moneta.feature.accounts.list

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.feature.accounts.USD
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.accounts.AMD
import app.moneta.feature.accounts.logic.BudgetEquation
import app.moneta.feature.accounts.today
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.YearMonth
import kotlinx.datetime.plus
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val cashInput = AccountInput("Наличные", AccountType.CASH, AMD, true, false, 100_000, today, null)
private val cardUsdInput = AccountInput("Карта USD", AccountType.CARD, USD, true, false, 10_000, today, null)
private val depositInput = AccountInput("Вклад", AccountType.DEPOSIT, AMD, false, false, 300_000, today, null)

@OptIn(ExperimentalCoroutinesApi::class)
class AccountsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@AccountsViewModelTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform), ratesModule) }
    private val accounts = application.koin.get<AccountRepository>()
    private val settings = application.koin.get<SettingsRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val exchangeRates = application.koin.get<ExchangeRateRepository>()
    private fun viewModel(budget: BudgetService? = null) = AccountsViewModel(
        accounts, settings, exchangeRates, application.koin.get<RateConverter>(), { flowOf(today) }, operations,
        application.koin.get<PayeeRepository>(), budget,
    )

    private fun budgetService(): BudgetService {
        val planner = RecurringPlanner(application.koin.get(), { flowOf(today) })
        return BudgetService(
            settings = settings, accounts = accounts, categories = application.koin.get(), operations = operations,
            budget = application.koin.get(), rates = exchangeRates, expectedRecurring = PlannerExpectedRecurring(planner, accounts),
            recurringPlanner = planner, today = { flowOf(today) }, computeDispatcher = dispatcher,
        )
    }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        application.close()
    }

    @Test
    fun `WHEN budget is started EXPECT budget money split into envelopes and free`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel(budgetService())
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(YearMonth(today.year, today.month))
        accounts.create(cashInput)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = BudgetEquation(inEnvelopes = Money(0, AMD), free = Money(100_000, AMD), gap = null)

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountsUiState.Content).summary.budget

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget and off-budget accounts exist EXPECT total of both groups in main currency`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        settings.setMainCurrency(AMD)
        accounts.create(cashInput)
        accounts.create(depositInput)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = 400_000L

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountsUiState.Content).summary.total.amountMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income is dated after today EXPECT budget group total does not include it`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        settings.setMainCurrency(AMD)
        val id = accounts.create(cashInput)
        operations.create(
            OperationInput(today.plus(DatePeriod(days = 1)), OperationDetails.Income(id, 300_000, null, null), null, emptySet()),
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = 100_000L

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountsUiState.Content).summary.inBudget.total.amountMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget flag of an account changes EXPECT account moves to the other group`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        settings.setMainCurrency(AMD)
        val id: AccountId = accounts.create(cashInput)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf("Наличные")

        // Do
        accounts.update(id, cashInput.copy(inBudget = false))
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountsUiState.Content).summary.offBudget.items.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN main currency is not chosen EXPECT totals in AMD and flag of missing choice`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        accounts.create(cashInput)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = false

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountsUiState.Content).mainCurrencyChosen

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate appears after first emission EXPECT total recounted with it`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        accounts.create(cardUsdInput)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = 4_000_000L

        // Do
        exchangeRates.upsert(ExchangeRateInput(today, USD, AMD, FixedDecimal.parse("400"), RateSource.CBA))
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountsUiState.Content).summary.total.amountMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a hidden budget account is in a currency of its own EXPECT it converted for the equation`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        exchangeRates.upsert(ExchangeRateInput(today, USD, AMD, FixedDecimal.parse("400"), RateSource.CBA))
        accounts.create(cardUsdInput.copy(archived = true))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = Money(4_000_000, AMD) to emptySet<CurrencyCode>()

        // Do
        advanceUntilIdle()
        val summary = (viewModel.state.value as AccountsUiState.Content).summary
        val actual = summary.hidden.single().converted to summary.missingRates

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no rate for a hidden budget account EXPECT its currency named`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        accounts.create(cardUsdInput.copy(archived = true))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = setOf(USD)

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountsUiState.Content).summary.missingRates

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an empty hidden account has no rate EXPECT none asked for and the equation adding up`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel(budgetService())
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(YearMonth(today.year, today.month))
        accounts.create(cardUsdInput.copy(startBalanceMinor = 0, archived = true))
        accounts.create(cashInput.copy(archived = true))
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf(emptySet<CurrencyCode>(), Money(100_000, AMD), Money(100_000, AMD), null)

        // Do
        advanceUntilIdle()
        val summary = (viewModel.state.value as AccountsUiState.Content).summary
        val equation = equationUi(summary)
        val actual = listOf(
            summary.missingRates,
            equation.total,
            equation.terms.map { if (it.sign == "−") -it.value else it.value }.reduce(Money::plus),
            summary.hidden.single { it.balance.currency == USD }.converted,
        )

        // Check
        assertEquals(expected, actual)
    }
}
