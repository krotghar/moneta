package app.moneta.feature.budget.state

import app.moneta.core.model.category.CategoryId
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.NoExpectedRecurring
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.SettingsRepository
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
private val december = YearMonth(2026, 12)
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)

@OptIn(ExperimentalCoroutinesApi::class)
class BudgetViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@BudgetViewModelTest.dispatcher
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
    private val service = BudgetService(
        settings = settings,
        accounts = accounts,
        categories = categories,
        operations = application.koin.get(),
        budget = application.koin.get(),
        rates = application.koin.get(),
        expectedRecurring = NoExpectedRecurring,
        recurringPlanner = RecurringPlanner(application.koin.get(), { flowOf(LocalDate(2026, 12, 31)) }),
        today = { flowOf(LocalDate(2026, 12, 31)) },
        computeDispatcher = dispatcher,
    )

    private val todaySource = TodaySource { flowOf(LocalDate(2026, 12, 31)) }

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
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), october)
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
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), september)

        // Do
        viewModel.setAllocated(food, viewModel.selectedMonth.value, Money(5_000, AMD))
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
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), november)
        val expected = true
        var actual = false

        // Do
        viewModel.setAllocated(food, viewModel.selectedMonth.value, Money(5_000, AMD)) { actual = true }
        advanceUntilIdle()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money moved in the shown month EXPECT both envelopes change and done callback runs`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(CategoryInput(null, "Cafe", CategoryKind.EXPENSE, false, null, null))
        val budget = application.koin.get<BudgetRepository>()
        budget.setAllocations(listOf(AllocationChange(food, november, Money(5_000, AMD))))
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), november)
        val expected = mapOf(food to 3_000L, cafe to 2_000L) to true
        var done = false

        // Do
        viewModel.move(food, cafe, viewModel.selectedMonth.value, Money(2_000, AMD)) { done = true }
        advanceUntilIdle()
        val actual = budget.observeAllocations(november, november).first().associate { it.categoryId to it.amount.amountMinor } to done

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN move rejected by budget EXPECT error is emitted`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), november)

        // Do
        viewModel.move(food, food, viewModel.selectedMonth.value, Money(2_000, AMD))
        val actual = viewModel.errors.first()

        // Check
        assertIs<DomainException.InvalidInput>(actual)
    }

    @Test
    fun `WHEN action rejected EXPECT done callback does not run`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), september)
        backgroundScope.launch { viewModel.errors.collect {} }
        val expected = false
        var actual = false

        // Do
        viewModel.setAllocated(food, viewModel.selectedMonth.value, Money(5_000, AMD)) { actual = true }
        advanceUntilIdle()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN remainder released EXPECT allocation of the month zeroed and done callback runs`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        service.setAllocated(food, december, Money(5_000, AMD))
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), december)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = Money(0, AMD) to true
        var done = false

        // Do
        viewModel.releaseToFree(food) { done = true }
        advanceUntilIdle()
        val envelope = (viewModel.state.value as BudgetUiState.Ready).envelopes.first { it.categoryId == food }
        val actual = envelope.allocated.total to done

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget started EXPECT start month saved`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), november)
        val expected = november

        // Do
        viewModel.startBudget(november)
        advanceUntilIdle()
        val actual = settings.observeBudgetSettings().first().startMonth

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are no operations EXPECT months from the budget start to the next one`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), december)
        backgroundScope.launch { viewModel.months.collect {} }
        val expected = october..YearMonth(2027, 1)

        // Do
        advanceUntilIdle()
        val actual = viewModel.months.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is older than the budget EXPECT months from its month`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val card = accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 0, LocalDate(2026, 1, 1), null))
        val operations = application.koin.get<OperationRepository>()
        operations.create(OperationInput(LocalDate(2026, 9, 20), OperationDetails.Expense(card, 100, null, null), null, emptySet()))
        val viewModel = BudgetViewModel(service, categories, accounts, operations, application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), december)
        backgroundScope.launch { viewModel.months.collect {} }
        val expected = september..YearMonth(2027, 1)

        // Do
        advanceUntilIdle()
        val actual = viewModel.months.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an older operation comes while the months are watched EXPECT them to start at its month`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val card = accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 0, LocalDate(2026, 1, 1), null))
        val operations = application.koin.get<OperationRepository>()
        val viewModel = BudgetViewModel(service, categories, accounts, operations, application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), december)
        backgroundScope.launch { viewModel.months.collect {} }
        advanceUntilIdle()
        val expected = september..YearMonth(2027, 1)

        // Do
        operations.create(OperationInput(LocalDate(2026, 9, 20), OperationDetails.Expense(card, 100, null, null), null, emptySet()))
        advanceUntilIdle()
        val actual = viewModel.months.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount typed for the shown month is saved after another was asked for EXPECT it in the shown one`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val budget = application.koin.get<BudgetRepository>()
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), november)
        val expected = listOf(food to 3_000L) to emptyList<Pair<CategoryId, Long>>()

        // Do
        viewModel.showMonth(december)
        viewModel.setAllocated(food, november, Money(3_000, AMD))
        advanceUntilIdle()
        val actual = budget.observeAllocations(november, november).first().map { it.categoryId to it.amount.amountMinor } to
            budget.observeAllocations(december, december).first().map { it.categoryId to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money is moved in the shown month after another was asked for EXPECT it moved in the shown one`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(CategoryInput(null, "Cafe", CategoryKind.EXPENSE, false, null, null))
        val budget = application.koin.get<BudgetRepository>()
        budget.setAllocations(listOf(AllocationChange(food, november, Money(5_000, AMD))))
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), november)
        val expected = mapOf(food to 3_000L, cafe to 2_000L) to emptyMap<CategoryId, Long>()

        // Do
        viewModel.showMonth(december)
        viewModel.move(food, cafe, november, Money(2_000, AMD))
        advanceUntilIdle()
        val actual = budget.observeAllocations(november, november).first().associate { it.categoryId to it.amount.amountMinor } to
            budget.observeAllocations(december, december).first().associate { it.categoryId to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money is moved to an archived group for its subcategory EXPECT it allocated to the group`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val home = categories.create(foodInput)
        val rent = categories.create(CategoryInput(home, "Rent", CategoryKind.EXPENSE, false, null, null))
        val card = accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 10_000, LocalDate(2026, 1, 1), null))
        val operations = application.koin.get<OperationRepository>()
        operations.create(OperationInput(LocalDate(2026, 11, 20), OperationDetails.Expense(card, 2_000, rent, null), null, emptySet()))
        categories.update(home, CategoryInput(null, "Food", CategoryKind.EXPENSE, true, null, null))
        val budget = application.koin.get<BudgetRepository>()
        val viewModel = BudgetViewModel(service, categories, accounts, operations, application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), november)
        val expected = listOf(home to 2_000L)

        // Do
        viewModel.move(null, home, november, Money(2_000, AMD))
        advanceUntilIdle()
        val actual = budget.observeAllocations(november, november).first().map { it.categoryId to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the month is the first one EXPECT previous does not go further`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), october)
        backgroundScope.launch { viewModel.months.collect {} }
        advanceUntilIdle()
        val expected = october

        // Do
        viewModel.showPreviousMonth()
        val actual = viewModel.selectedMonth.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the month is the one after the current EXPECT next does not go further`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val viewModel = BudgetViewModel(service, categories, accounts, application.koin.get(), application.koin.get(), settings, application.koin.get(), todaySource, application.koin.get(), YearMonth(2027, 1))
        backgroundScope.launch { viewModel.months.collect {} }
        advanceUntilIdle()
        val expected = YearMonth(2027, 1)

        // Do
        viewModel.showNextMonth()
        val actual = viewModel.selectedMonth.value

        // Check
        assertEquals(expected, actual)
    }
}
