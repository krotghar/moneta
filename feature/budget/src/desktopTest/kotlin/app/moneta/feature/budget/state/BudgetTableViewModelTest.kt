package app.moneta.feature.budget.state

import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.OperationRepository
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.NoExpectedRecurring
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
private const val SEP = "\u2006\u2060"
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val cafeInput = CategoryInput(null, "Cafe", CategoryKind.EXPENSE, false, null, null)
private val cardInput = AccountInput(
    "Card", AccountType.CARD, AMD, inBudget = true, archived = false,
    startBalanceMinor = 100_000, startDate = LocalDate(2026, 1, 1), loanTerms = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class BudgetTableViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        // A separate dispatcher on the same scheduler makes every database call a real suspension point.
        override val dispatcher: CoroutineDispatcher = StandardTestDispatcher(this@BudgetTableViewModelTest.dispatcher.scheduler)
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
    private val budget = application.koin.get<BudgetRepository>()

    /** Written from elsewhere right before the next read of one month, as a sync would. */
    private var outside = emptyList<AllocationChange>()
    private val synced = object : BudgetRepository by budget {
        override fun observeAllocations(from: YearMonth, to: YearMonth) = flow {
            if (from == to && outside.isNotEmpty()) {
                val changes = outside
                outside = emptyList()
                budget.setAllocations(changes)
            }
            emitAll(budget.observeAllocations(from, to))
        }
    }
    private val service = BudgetService(
        settings = settings,
        accounts = accounts,
        categories = categories,
        operations = application.koin.get(),
        budget = synced,
        rates = application.koin.get(),
        expectedRecurring = NoExpectedRecurring,
        recurringPlanner = RecurringPlanner(application.koin.get(), { flowOf(LocalDate(2026, 12, 31)) }),
        today = { flowOf(LocalDate(2026, 12, 31)) },
        computeDispatcher = dispatcher,
    )
    private val undo = UndoHistory()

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
    fun `WHEN amount written EXPECT a step told by the name and the amount`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = BudgetTableViewModel(service, categories, undo)
        val expected = listOf(Money(4_500_000, AMD)) to "Food: 45${SEP}000"

        // Do
        viewModel.write(food, "Food", november, AllocationInput.Set(4_500_000))
        advanceUntilIdle()
        val actual = budget.observeAllocations(november, november).first().map { it.amount } to undo.notice.value?.text

        // Check
        assertEquals<Pair<List<Money>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN written amount undone EXPECT that month back and others untouched`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(100, AMD)), AllocationChange(food, december, Money(500, AMD))))
        val viewModel = BudgetTableViewModel(service, categories, undo)
        viewModel.write(food, "Food", november, AllocationInput.Set(500))
        advanceUntilIdle()
        val expected = listOf(november to Money(100, AMD), december to Money(500, AMD))

        // Do
        undo.undoLast()
        val actual = budget.observeAllocations(november, december).first().map { it.month to it.amount }.sortedBy { it.first }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two additions asked one after another EXPECT both added`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = BudgetTableViewModel(service, categories, undo)
        val expected = listOf(Money(1_000, AMD))

        // Do
        viewModel.write(food, "Food", november, AllocationInput.Add(500))
        viewModel.write(food, "Food", november, AllocationInput.Add(500))
        advanceUntilIdle()
        val actual = budget.observeAllocations(november, november).first().map { it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last month repeated and undone once EXPECT every envelope empty again`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        budget.setAllocations(listOf(AllocationChange(food, october, Money(300, AMD)), AllocationChange(cafe, october, Money(400, AMD))))
        val viewModel = BudgetTableViewModel(service, categories, undo)
        viewModel.fillAsLastMonth(november)
        advanceUntilIdle()
        val filled = budget.observeAllocations(november, november).first().associate { it.categoryId to it.amount.amountMinor }
        val told = undo.notice.value?.text
        val expected = Triple(mapOf(food to 300L, cafe to 400L), "Как в октябре: конвертов — 2", mapOf(food to 0L, cafe to 0L))

        // Do
        undo.undoLast()
        val after = budget.observeAllocations(november, november).first().associate { it.categoryId to it.amount.amountMinor }
        val actual = Triple(filled, told, after)

        // Check
        assertEquals<Triple<Map<*, Long>, String?, Map<*, Long>>>(expected, actual)
    }

    @Test
    fun `WHEN amount typed by hand after a bulk action EXPECT undo of the action to keep it`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        budget.setAllocations(listOf(AllocationChange(food, october, Money(300, AMD)), AllocationChange(cafe, october, Money(400, AMD))))
        val viewModel = BudgetTableViewModel(service, categories, undo)
        viewModel.fillAsLastMonth(november)
        advanceUntilIdle()
        service.setAllocated(cafe, november, Money(900, AMD))
        val expected = mapOf(food to 0L, cafe to 900L)

        // Do
        undo.undoLast()
        val actual = budget.observeAllocations(november, november).first().associate { it.categoryId to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a written amount was changed by hand after EXPECT undo to refuse it and keep the hand one`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = BudgetTableViewModel(service, categories, undo)
        viewModel.write(food, "Food", november, AllocationInput.Set(500))
        advanceUntilIdle()
        service.setAllocated(food, november, Money(700, AMD))
        val expected = true to 700L

        // Do
        undo.undoLast()
        val refused = undo.notice.value?.text == "Не вернуть: конверт с тех пор изменили"
        val stored = budget.observeAllocations(november, november).first().single().amount.amountMinor
        val actual = refused to stored

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN covering from a narrow window finds no free money EXPECT it said to that window`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val card = accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 0, LocalDate(2026, 1, 1), null))
        val spent = OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 1_000, food, null), null, emptySet())
        application.koin.get<OperationRepository>().create(spent)
        val viewModel = BudgetTableViewModel(service, categories, undo)
        val expected = "Свободных денег нет — покрывать нечем"

        // Do
        viewModel.coverAll(november, onPhone = true)
        advanceUntilIdle()
        val actual = viewModel.phoneMessages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sum changed between the plan and the write EXPECT nothing written and a message`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        budget.setAllocations(listOf(AllocationChange(food, october, Money(300, AMD)), AllocationChange(cafe, october, Money(400, AMD))))
        val viewModel = BudgetTableViewModel(service, categories, undo)
        outside = listOf(AllocationChange(cafe, november, Money(900, AMD)))
        val expected = Triple(mapOf(cafe to 900L), "Не получилось: Суммы изменились, повторите", null)

        // Do
        viewModel.fillAsLastMonth(november)
        advanceUntilIdle()
        val written = budget.observeAllocations(november, november).first().associate { it.categoryId to it.amount.amountMinor }
        val actual = Triple(written, viewModel.messages.first(), undo.notice.value)

        // Check
        assertEquals<Triple<Map<*, Long>, String, Any?>>(expected, actual)
    }

    @Test
    fun `WHEN overspending covered EXPECT the envelope brought to zero in one step`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        accounts.create(cardInput)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(-700, AMD))))
        val viewModel = BudgetTableViewModel(service, categories, undo)
        val expected = listOf(Money(0, AMD)) to "Распределено в 1 конверт"

        // Do
        viewModel.coverAll(november)
        advanceUntilIdle()
        val actual = budget.observeAllocations(november, november).first().map { it.amount } to undo.notice.value?.text

        // Check
        assertEquals<Pair<List<Money>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN nothing to cover with EXPECT a message and no step`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(-700, AMD)), AllocationChange(cafe, november, Money(1_000, AMD))))
        val viewModel = BudgetTableViewModel(service, categories, undo)
        val expected = "Свободных денег нет — покрывать нечем" to null

        // Do
        viewModel.coverAll(november)
        advanceUntilIdle()
        val actual = viewModel.messages.first() to undo.notice.value

        // Check
        assertEquals<Pair<String, Any?>>(expected, actual)
    }

    @Test
    fun `WHEN move undone EXPECT both envelopes back`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(1_000, AMD))))
        val viewModel = BudgetTableViewModel(service, categories, undo)
        viewModel.move(food, cafe, november, Money(400, AMD), "Food → Cafe · 4")
        advanceUntilIdle()
        val expected = "Food → Cafe · 4" to mapOf(food to 1_000L, cafe to 0L)
        val told = undo.notice.value?.text

        // Do
        undo.undoLast()
        val actual = told to budget.observeAllocations(november, november).first().associate { it.categoryId to it.amount.amountMinor }

        // Check
        assertEquals<Pair<String?, Map<*, Long>>>(expected, actual)
    }

    @Test
    fun `WHEN one end of a move changed before undo EXPECT nothing written`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(1_000, AMD))))
        val viewModel = BudgetTableViewModel(service, categories, undo)
        viewModel.move(food, cafe, november, Money(400, AMD), "Food → Cafe · 4")
        advanceUntilIdle()
        service.setAllocated(cafe, november, Money(900, AMD))
        val expected = mapOf(food to 600L, cafe to 900L) to "Не вернуть: конверт с тех пор изменили"

        // Do
        undo.undoLast()
        val actual = budget.observeAllocations(november, november).first()
            .associate { it.categoryId to it.amount.amountMinor } to undo.notice.value?.text

        // Check
        assertEquals<Pair<Map<*, Long>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN undo asked while a write is on its way EXPECT that write undone, not the one before`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = BudgetTableViewModel(service, categories, undo)
        viewModel.write(food, "Food", november, AllocationInput.Set(100))
        advanceUntilIdle()
        viewModel.write(food, "Food", november, AllocationInput.Set(200))
        val expected = true to listOf(Money(100, AMD))

        // Do
        val taken = viewModel.undoAfterWrites()
        advanceUntilIdle()
        val actual = taken to budget.observeAllocations(november, november).first().map { it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is being written EXPECT undo left to the shell`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = BudgetTableViewModel(service, categories, undo)
        viewModel.write(food, "Food", november, AllocationInput.Set(100))
        advanceUntilIdle()
        val expected = false to listOf(Money(100, AMD))

        // Do
        val taken = viewModel.undoAfterWrites()
        advanceUntilIdle()
        val actual = taken to budget.observeAllocations(november, november).first().map { it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN write rejected EXPECT a message and no step`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        val food = categories.create(foodInput)
        val viewModel = BudgetTableViewModel(service, categories, undo)
        val expected = "Не получилось: Month 2026-10 is before the budget start 2026-11" to null

        // Do
        viewModel.write(food, "Food", october, AllocationInput.Set(100))
        advanceUntilIdle()
        val actual = viewModel.messages.first() to undo.notice.value

        // Check
        assertEquals<Pair<String, Any?>>(expected, actual)
    }

    @Test
    fun `WHEN envelope released and undone EXPECT its allocation back`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        budget.setAllocations(listOf(AllocationChange(food, december, Money(500, AMD))))
        val viewModel = BudgetTableViewModel(service, categories, undo)
        viewModel.release(food, "Food")
        advanceUntilIdle()
        val told = undo.notice.value?.text
        val expected = "Food: остаток возвращён в Свободные" to listOf(Money(500, AMD))

        // Do
        undo.undoLast()
        val actual = told to budget.observeAllocations(december, december).first().map { it.amount }

        // Check
        assertEquals<Pair<String?, List<Money>>>(expected, actual)
    }

    @Test
    fun `WHEN the awaited write is rejected EXPECT undo to leave the edit before it`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        val food = categories.create(foodInput)
        val viewModel = BudgetTableViewModel(service, categories, undo)
        viewModel.write(food, "Food", november, AllocationInput.Set(100))
        advanceUntilIdle()
        viewModel.write(food, "Food", october, AllocationInput.Set(200))
        val expected = true to listOf(Money(100, AMD))

        // Do
        val taken = viewModel.undoAfterWrites()
        advanceUntilIdle()
        val actual = taken to budget.observeAllocations(november, november).first().map { it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN undo asked twice while a write is on its way EXPECT the two last edits undone`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = BudgetTableViewModel(service, categories, undo)
        viewModel.write(food, "Food", november, AllocationInput.Set(100))
        advanceUntilIdle()
        viewModel.write(food, "Food", november, AllocationInput.Set(200))
        val expected = listOf(Money(0, AMD))

        // Do
        viewModel.undoAfterWrites()
        viewModel.undoAfterWrites()
        advanceUntilIdle()
        val actual = budget.observeAllocations(november, november).first().map { it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the plan holds an envelope in another currency EXPECT nothing written and a message about it`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        budget.setAllocations(
            listOf(
                AllocationChange(food, october, Money(300, AMD)),
                AllocationChange(cafe, october, Money(400, AMD)),
                AllocationChange(cafe, november, Money(900, CurrencyCode("USD"))),
            ),
        )
        val viewModel = BudgetTableViewModel(service, categories, undo)
        val expected = Triple(mapOf(cafe to 900L), "Не получилось: Сумма конверта в другой валюте", null)

        // Do
        viewModel.fillAsLastMonth(november)
        advanceUntilIdle()
        val written = budget.observeAllocations(november, november).first().associate { it.categoryId to it.amount.amountMinor }
        val actual = Triple(written, viewModel.messages.first(), undo.notice.value)

        // Check
        assertEquals<Triple<Map<*, Long>, String, Any?>>(expected, actual)
    }

    @Test
    fun `WHEN covering asked again with nothing left in the red EXPECT no message`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        accounts.create(cardInput)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(-700, AMD))))
        val viewModel = BudgetTableViewModel(service, categories, undo)
        val messages = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.messages.collect { messages += it } }
        val expected = emptyList<String>()

        // Do
        viewModel.coverAll(november)
        viewModel.coverAll(november)
        advanceUntilIdle()
        val actual = messages.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a form assigned EXPECT it written in one step and taken back whole`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(100, AMD))))
        val viewModel = BudgetTableViewModel(service, categories, undo)
        val expected = listOf(setOf(700L, 300L), setOf(100L, 0L)) to listOf(true)
        val answers = mutableListOf<Boolean>()

        // Do
        viewModel.assign(november, mapOf(food to Money(700, AMD), cafe to Money(300, AMD)), answers::add)
        advanceUntilIdle()
        val written = budget.observeAllocations(november, november).first().map { it.amount.amountMinor }.toSet()
        undo.undoLast()
        advanceUntilIdle()
        val back = budget.observeAllocations(november, november).first().map { it.amount.amountMinor }.toSet()
        val actual = listOf(written, back) to answers.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a write is refused EXPECT the form told so`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val viewModel = BudgetTableViewModel(service, categories, undo)
        val expected = listOf(false)
        val actual = mutableListOf<Boolean>()

        // Do
        viewModel.move(food, food, november, Money(100, AMD), "Food → Food", actual::add)
        advanceUntilIdle()

        // Check
        assertEquals<List<Boolean>>(expected, actual)
    }
}
