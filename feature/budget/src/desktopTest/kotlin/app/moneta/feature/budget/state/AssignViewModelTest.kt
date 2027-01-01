package app.moneta.feature.budget.state

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.NoExpectedRecurring
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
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

private val AMD = CurrencyCode("AMD")
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val cardInput = AccountInput(
    "Card", AccountType.CARD, AMD, inBudget = true, archived = false,
    startBalanceMinor = 100_000, startDate = LocalDate(2026, 1, 1), loanTerms = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class AssignViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@AssignViewModelTest.dispatcher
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
    private val budget = application.koin.get<BudgetRepository>()
    private val service = BudgetService(
        settings = settings,
        accounts = accounts,
        categories = categories,
        operations = operations,
        budget = budget,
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
    fun `WHEN amount typed EXPECT the month counted with it and nothing written`() = runTest(dispatcher) {
        // Prepare
        val (food, _) = twoEnvelopes()
        val viewModel = AssignViewModel(service, categories, november)
        advanceUntilIdle()
        val expected = Triple(Money(-1_200, AMD), Money(900, AMD), Money(500, AMD))

        // Do
        viewModel.focus(food)
        viewModel.press(KeypadKey.Digit(7))
        advanceUntilIdle()
        val ready = viewModel.state.value!!.budget
        val actual = Triple(ready.free, ready.rows.first { it.categoryId == food }.held, stored(food))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first digit typed EXPECT it replaces the amount and the next one follows it`() = runTest(dispatcher) {
        // Prepare
        val (food, _) = twoEnvelopes()
        val viewModel = AssignViewModel(service, categories, november)
        advanceUntilIdle()
        val expected = "12"

        // Do
        viewModel.focus(food)
        viewModel.press(KeypadKey.Digit(1))
        viewModel.press(KeypadKey.Digit(2))
        advanceUntilIdle()
        val state = viewModel.state.value!!
        val actual = state.fieldText(state.budget.rows.first { it.categoryId == food })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount typed back to the stored one EXPECT nothing to save`() = runTest(dispatcher) {
        // Prepare
        val (food, _) = twoEnvelopes()
        val viewModel = AssignViewModel(service, categories, november)
        advanceUntilIdle()
        val expected = listOf(true, false) to emptyMap<CategoryId, Money>()

        // Do
        viewModel.focus(food)
        viewModel.press(KeypadKey.Digit(7))
        advanceUntilIdle()
        val typed = viewModel.state.value!!.changed
        viewModel.press(KeypadKey.Backspace)
        viewModel.press(KeypadKey.Digit(5))
        advanceUntilIdle()
        val actual = listOf(typed, viewModel.state.value!!.changed) to viewModel.typed()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN filled as last month EXPECT only the empty envelopes filled`() = runTest(dispatcher) {
        // Prepare
        val (_, cafe) = twoEnvelopes()
        val viewModel = AssignViewModel(service, categories, november)
        advanceUntilIdle()
        val expected = mapOf(cafe to Money(300, AMD))

        // Do
        viewModel.fillAsLastMonth()
        advanceUntilIdle()
        val actual = viewModel.typed()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN covered right after a key EXPECT the plan made with that key`() = runTest(dispatcher) {
        // Prepare
        val (food, cafe) = twoEnvelopes()
        accounts.create(cardInput)
        val card = accounts.observeAccounts().first().single().id
        operations.create(OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 1_000, food, null), null, emptySet()))
        operations.create(OperationInput(LocalDate(2026, 11, 6), OperationDetails.Expense(card, 1_000, cafe, null), null, emptySet()))
        val viewModel = AssignViewModel(service, categories, november)
        advanceUntilIdle()
        val expected = mapOf(food to Money(800, AMD), cafe to Money(900, AMD))

        // Do
        viewModel.focus(cafe)
        viewModel.press(KeypadKey.Digit(9))
        viewModel.coverAll()
        advanceUntilIdle()
        val actual = viewModel.typed()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is free to cover with EXPECT it said and nothing typed`() = runTest(dispatcher) {
        // Prepare
        val (food, _) = twoEnvelopes()
        accounts.create(cardInput.copy(startBalanceMinor = 0))
        val card = accounts.observeAccounts().first().single().id
        operations.create(OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 1_000, food, null), null, emptySet()))
        val viewModel = AssignViewModel(service, categories, november)
        advanceUntilIdle()
        val expected = "Свободных денег нет — покрывать нечем" to emptyMap<CategoryId, Money>()

        // Do
        viewModel.coverAll()
        val actual = viewModel.messages.first() to viewModel.typed()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the last row is done EXPECT the keypad hidden and shown again by a touch`() = runTest(dispatcher) {
        // Prepare
        val (food, cafe) = twoEnvelopes()
        val viewModel = AssignViewModel(service, categories, november)
        advanceUntilIdle()
        val expected = listOf(cafe to true, food to true, food to false, food to true)

        // Do
        val actual = buildList {
            fun note() = add(viewModel.state.value!!.let { it.focus to it.keypadShown })
            viewModel.focus(cafe)
            advanceUntilIdle()
            note()
            repeat(2) {
                viewModel.next()
                advanceUntilIdle()
                note()
            }
            viewModel.focus(food)
            advanceUntilIdle()
            note()
        }

        // Check
        assertEquals<Any>(expected, actual)
    }

    @Test
    fun `WHEN filled as last month EXPECT the money of the group itself left to its card`() = runTest(dispatcher) {
        // Prepare
        val (food, cafe) = twoEnvelopes()
        val bread = categories.create(foodInput.copy(name = "Bread", parentId = cafe))
        budget.setAllocations(listOf(AllocationChange(bread, october, Money(100, AMD))))
        val viewModel = AssignViewModel(service, categories, november)
        advanceUntilIdle()
        val expected = listOf(bread, food) to mapOf(bread to Money(100, AMD))

        // Do
        viewModel.fillAsLastMonth()
        advanceUntilIdle()
        val actual = viewModel.state.value!!.budget.typedRows().map { it.categoryId } to viewModel.typed()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN covered EXPECT the minus of the group itself left to its card`() = runTest(dispatcher) {
        // Prepare
        val (food, cafe) = twoEnvelopes()
        val bread = categories.create(foodInput.copy(name = "Bread", parentId = cafe))
        accounts.create(cardInput)
        val card = accounts.observeAccounts().first().single().id
        listOf(cafe to 1_000L, bread to 400L).forEach { (category, amount) ->
            operations.create(OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, amount, category, null), null, emptySet()))
        }
        val viewModel = AssignViewModel(service, categories, november)
        advanceUntilIdle()
        val expected = mapOf(bread to Money(400, AMD))

        // Do
        viewModel.coverAll()
        advanceUntilIdle()
        val actual = viewModel.typed()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the only subcategory is archived EXPECT the parent typed as an envelope`() = runTest(dispatcher) {
        // Prepare
        val (food, cafe) = twoEnvelopes()
        categories.create(foodInput.copy(name = "Bread", parentId = cafe, archived = true))
        val viewModel = AssignViewModel(service, categories, november)
        val expected = listOf(cafe, food)

        // Do
        advanceUntilIdle()
        val actual = viewModel.state.value!!.budget.typedRows().map { it.categoryId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a quick amount is taken EXPECT it typed and ready to be saved`() = runTest(dispatcher) {
        // Prepare
        val (food, _) = twoEnvelopes()
        val viewModel = AssignViewModel(service, categories, november)
        advanceUntilIdle()
        val expected = mapOf(food to Money(900, AMD))

        // Do
        viewModel.focus(food)
        viewModel.offer(Money(900, AMD))
        advanceUntilIdle()
        val actual = viewModel.typed()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a digit follows a quick amount EXPECT it replaces the amount`() = runTest(dispatcher) {
        // Prepare
        val (food, _) = twoEnvelopes()
        val viewModel = AssignViewModel(service, categories, november)
        advanceUntilIdle()
        val expected = mapOf(food to Money(700, AMD))

        // Do
        viewModel.focus(food)
        viewModel.offer(Money(900, AMD))
        viewModel.press(KeypadKey.Digit(7))
        advanceUntilIdle()
        val actual = viewModel.typed()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN what is filled is written EXPECT the free money as it was counted`() = runTest(dispatcher) {
        // Prepare
        val (_, cafe) = twoEnvelopes()
        categories.create(foodInput.copy(name = "Bread", parentId = cafe))
        val viewModel = AssignViewModel(service, categories, november)
        advanceUntilIdle()
        viewModel.fillAsLastMonth()
        advanceUntilIdle()
        val expected = viewModel.state.value!!.budget.free

        // Do
        budget.setAllocations(viewModel.typed().map { (category, amount) -> AllocationChange(category, november, amount) })
        advanceUntilIdle()
        val actual = viewModel.state.value!!.budget.free

        // Check
        assertEquals(expected, actual)
    }

    /** «Food» with 500 in November, «Cafe» with 300 in October only. */
    private suspend fun twoEnvelopes(): Pair<CategoryId, CategoryId> {
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(foodInput.copy(name = "Cafe"))
        budget.setAllocations(
            listOf(
                AllocationChange(food, october, Money(200, AMD)),
                AllocationChange(cafe, october, Money(300, AMD)),
                AllocationChange(food, november, Money(500, AMD)),
            ),
        )
        return food to cafe
    }

    private suspend fun stored(id: CategoryId): Money? = budget.observeAllocations(november, november).first().firstOrNull { it.categoryId == id }?.amount
}
