package app.moneta.feature.budget.state

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.NoExpectedRecurring
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val cafeInput = CategoryInput(null, "Cafe", CategoryKind.EXPENSE, false, null, null)

@OptIn(ExperimentalCoroutinesApi::class)
class AllocateViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@AllocateViewModelTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val settings = application.koin.get<SettingsRepository>()
    private val categories = application.koin.get<CategoryRepository>()
    private val accounts = application.koin.get<AccountRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val service = BudgetService(
        settings = settings,
        accounts = accounts,
        categories = categories,
        operations = operations,
        budget = application.koin.get(),
        rates = application.koin.get(),
        expectedRecurring = NoExpectedRecurring,
        recurringPlanner = RecurringPlanner(application.koin.get(), { flowOf(LocalDate(2026, 12, 31)) }),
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
    fun `WHEN focus and keypad state set EXPECT screen coming back reads them`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = AllocateViewModel(service, categories, october)
        val expected = food to false

        // Do
        viewModel.pin(food)
        viewModel.setKeypadShown(false)
        val actual = viewModel.focus to viewModel.keypadShown

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN screen closed with focus set EXPECT focus cleared and keypad shown again`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = AllocateViewModel(service, categories, october)
        viewModel.pin(food)
        viewModel.setKeypadShown(false)
        val expected = null to true

        // Do
        viewModel.pin(null)
        val actual = viewModel.focus to viewModel.keypadShown

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount set EXPECT allocation saved and free recalculated`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = AllocateViewModel(service, categories, october)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Money(-5_000, AMD) to Money(5_000, AMD)

        // Do
        viewModel.setAllocated(food, 5_000)
        advanceUntilIdle()
        val ready = viewModel.state.value as AllocateUiState.Ready
        val actual = ready.free to ready.rows.first { it.categoryId == food }.allocated

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount set EXPECT free never returns to the old value in any state`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = AllocateViewModel(service, categories, october)
        val states = mutableListOf<AllocateUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.toList(states) }
        advanceUntilIdle()
        val expected = listOf(Money(-5_000, AMD))

        // Do
        viewModel.setAllocated(food, 5_000)
        advanceUntilIdle()
        val actual = states.filterIsInstance<AllocateUiState.Ready>().map { it.free }.dropWhile { it == Money(0, AMD) }.distinct()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation changed outside after the typed amount was confirmed EXPECT row shows the outside amount and is not pending`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = AllocateViewModel(service, categories, october)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setAllocated(food, 5_000)
        advanceUntilIdle()
        val expected = Money(3_000, AMD) to false

        // Do
        service.setAllocated(food, october, Money(3_000, AMD))
        advanceUntilIdle()
        val row = (viewModel.state.value as AllocateUiState.Ready).rows.first { it.categoryId == food }
        val actual = row.allocated to row.pending

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount shown in the row is set again EXPECT nothing written`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = AllocateViewModel(service, categories, october)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val budget = application.koin.get<BudgetRepository>()
        val expected = budget.observeAllocations(october, october).first()

        // Do
        viewModel.setAllocated(food, 0)
        advanceUntilIdle()
        val actual = budget.observeAllocations(october, october).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount set twice quickly EXPECT last amount saved`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = AllocateViewModel(service, categories, october)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Money(2_000, AMD) to false

        // Do
        viewModel.setAllocated(food, 1_000)
        runCurrent()
        viewModel.setAllocated(food, 2_000)
        advanceUntilIdle()
        val row = (viewModel.state.value as AllocateUiState.Ready).rows.first { it.categoryId == food }
        val actual = row.allocated to row.pending

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amounts set for two envelopes EXPECT both saved`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        val viewModel = AllocateViewModel(service, categories, october)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = mapOf(food to Money(1_000, AMD), cafe to Money(2_000, AMD))

        // Do
        viewModel.setAllocated(food, 1_000)
        viewModel.setAllocated(cafe, 2_000)
        advanceUntilIdle()
        val rows = (viewModel.state.value as AllocateUiState.Ready).rows
        val actual = mapOf(food to rows.first { it.categoryId == food }.allocated, cafe to rows.first { it.categoryId == cafe }.allocated)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several envelopes set at once EXPECT all saved to the budget`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        val viewModel = AllocateViewModel(service, categories, october)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setAllocated(food, 1_000)
        advanceUntilIdle()
        val expected = mapOf(food to Money(3_000, AMD), cafe to Money(2_000, AMD))

        // Do
        viewModel.setAll(mapOf(food to Money(3_000, AMD), cafe to Money(2_000, AMD)))
        advanceUntilIdle()
        val actual = application.koin.get<BudgetRepository>().observeAllocations(october, october).first()
            .associate { it.categoryId to it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN write rejected EXPECT error emitted`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = AllocateViewModel(service, categories, october)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setAllocated(food, 5_000)
        settings.setBudgetStartMonth(november)

        // Do
        val actual = viewModel.errors.first()

        // Check
        assertIs<DomainException.InvalidInput>(actual)
    }

    @Test
    fun `WHEN write rejected EXPECT draft dropped and free back to service value`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = AllocateViewModel(service, categories, october)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setAllocated(food, 5_000)
        settings.setBudgetStartMonth(november)
        viewModel.errors.first()
        settings.setBudgetStartMonth(october)
        advanceUntilIdle()
        val expected = Money(0, AMD)

        // Do
        val actual = (viewModel.state.value as AllocateUiState.Ready).free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN previous month had spending EXPECT row shows it`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val card = accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 0, LocalDate(2026, 1, 1), null))
        operations.create(
            OperationInput(LocalDate(2026, 10, 10), OperationDetails.Expense(card, 1_420_000, food, null), null, emptySet()),
        )
        val viewModel = AllocateViewModel(service, categories, november)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = Money(1_420_000, AMD)

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AllocateUiState.Ready).rows.first { it.categoryId == food }.lastMonthSpent

        // Check
        assertEquals(expected, actual)
    }
}
