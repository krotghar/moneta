package app.moneytracker.feature.budget.state

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.budget.BudgetService
import app.moneytracker.core.budget.NoExpectedRecurring
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

private val AMD = CurrencyCode("AMD")
private val september = YearMonth(2026, 9)
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)

@OptIn(ExperimentalCoroutinesApi::class)
class BudgetViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@BudgetViewModelTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MoneyTrackerDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val settings = application.koin.get<SettingsRepository>()
    private val categories = application.koin.get<CategoryRepository>()
    private val accounts = application.koin.get<AccountRepository>()
    private val service = BudgetService(
        settings = settings,
        accounts = accounts,
        categories = categories,
        operations = application.koin.get(),
        budget = application.koin.get(),
        rates = application.koin.get(),
        expectedRecurring = NoExpectedRecurring,
        today = { flowOf(LocalDate(2026, 12, 31)) },
        computeDispatcher = dispatcher,
    )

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
    fun `WHEN next month selected EXPECT state of that month`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, october)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = november

        // Do
        viewModel.showNextMonth()
        advanceUntilIdle()
        val actual = (viewModel.state.value as BudgetUiState.Ready).month

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN action rejected by budget EXPECT error is emitted`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, september)

        // Do
        viewModel.setAllocated(food, Money(5_000, AMD))
        val actual = viewModel.errors.first()

        // Check
        assertIs<DomainException.InvalidInput>(actual)
    }

    @Test
    fun `WHEN action accepted EXPECT done callback runs`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, november)
        val expected = true
        var actual = false

        // Do
        viewModel.setAllocated(food, Money(5_000, AMD)) { actual = true }
        advanceUntilIdle()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN action rejected EXPECT done callback does not run`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, september)
        backgroundScope.launch { viewModel.errors.collect {} }
        val expected = false
        var actual = false

        // Do
        viewModel.setAllocated(food, Money(5_000, AMD)) { actual = true }
        advanceUntilIdle()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget started EXPECT start month saved`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, november)
        val expected = november

        // Do
        viewModel.startBudget(november)
        advanceUntilIdle()
        val actual = settings.observeBudgetSettings().first().startMonth

        // Check
        assertEquals(expected, actual)
    }
}
