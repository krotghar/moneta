package app.moneta.feature.operations.feed

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.database.databaseModule
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.operations.deletion.RepositoryOperationDeletion
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.YearMonth
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Instant

private val dram = CurrencyCode("AMD")
private val november30 = LocalDate(2026, 11, 30)
private val october31 = LocalDate(2026, 10, 31)
private val december25 = LocalDate(2026, 12, 25)
private val cardInput = AccountInput("Карта", AccountType.CARD, dram, true, false, 0, LocalDate(2026, 1, 1), null)
private val cashInput = AccountInput("Наличные", AccountType.CASH, dram, true, false, 0, LocalDate(2026, 1, 1), null)
private val foodInput = CategoryInput(null, "Еда", CategoryKind.EXPENSE, false, null, null)

@OptIn(ExperimentalCoroutinesApi::class)
class OperationsFeedViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@OperationsFeedViewModelTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform), ratesModule) }
    private val koin = application.koin
    private val accounts = koin.get<AccountRepository>()
    private val categories = koin.get<CategoryRepository>()
    private val operations = koin.get<OperationRepository>()
    private val recurringRules = koin.get<RecurringOperationRepository>()
    private val deletion = RepositoryOperationDeletion(operations, recurringRules, CoroutineScope(SupervisorJob() + dispatcher))
    private val clock = object : Clock {
        override fun now(): Instant = Instant.parse("2026-11-30T08:00:00Z")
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

    private val requests = FeedRequests()

    private fun viewModel(day: Flow<LocalDate> = flowOf(LocalDate(2026, 11, 30))): OperationsFeedViewModel {
        val planner = RecurringPlanner(koin.get(), TodaySource { day })
        val budget = BudgetService(
            settings = koin.get(),
            accounts = accounts,
            categories = categories,
            operations = operations,
            budget = koin.get(),
            rates = koin.get(),
            expectedRecurring = PlannerExpectedRecurring(planner, accounts),
            recurringPlanner = planner,
            today = TodaySource { day },
            computeDispatcher = dispatcher,
        )
        return OperationsFeedViewModel(
        operations = operations,
        accounts = accounts,
        categories = categories,
        payees = koin.get(),
        tags = koin.get(),
        settings = koin.get(),
        exchangeRates = koin.get(),
        rateConverter = koin.get(),
        clock = clock,
        planner = planner,
        deletion = deletion,
        recurring = recurringRules,
        budget = budget,
        requests = requests,
    )
    }

    private val FeedUiState.Content.operationRows: List<FeedRow>
        get() = timeline.items.filterIsInstance<FeedItem.Operation>().map { it.row }

    private val FeedUiState.Content.awaiting: List<FeedItem.Recurring>
        get() = timeline.items.filterIsInstance<FeedItem.Recurring>()

    private val FeedUiState.Content.futureRows: List<PlannedOperation>
        get() = timeline.items.filterIsInstance<FeedItem.Future>().map { it.row }

    @Test
    fun `WHEN feed is opened EXPECT all time is selected`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = "Всё время"

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).chips.month

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN feed is opened with operations of different months EXPECT all of them newest first`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        operations.create(OperationInput(october31, OperationDetails.Expense(card, 2_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf(1_000L, 2_000L)

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).operationRows.map { it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is dated after today EXPECT it is not among the days`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        operations.create(OperationInput(december25, OperationDetails.Income(card, 300_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf(1_000L)

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).operationRows.map { it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations are dated after today EXPECT they are planned rows nearest first under the farthest days`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val later = operations.create(
            OperationInput(LocalDate(2026, 12, 31), OperationDetails.Expense(card, 50_000, null, null), null, emptySet()),
        )
        val salary = operations.create(
            OperationInput(december25, OperationDetails.Income(card, 300_000, null, null), null, emptySet()),
        )
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf(later, salary)

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).futureRows.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the date of a planned operation comes EXPECT it moves from the planned rows to today`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        operations.create(OperationInput(december25, OperationDetails.Income(card, 300_000, null, null), null, emptySet()))
        val currentDay = MutableStateFlow(november30)
        val viewModel = viewModel(currentDay)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = emptyList<PlannedOperation>() to listOf(300_000L)

        // Do
        currentDay.value = december25
        advanceUntilIdle()
        val content = viewModel.state.value as FeedUiState.Content
        val actual = content.futureRows to content.operationRows.map { it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    private suspend fun monthlyRule(card: AccountId, amountMinor: Long = 8_000, start: LocalDate = november30): RecurringOperationId =
        recurringRules.create(
            RecurringOperationInput(
                OperationDetails.Expense(card, amountMinor, null, null),
                null,
                RecurrenceRule(start, start, PeriodUnit.MONTH, 1),
            ),
        )

    @Test
    fun `WHEN rule is due today EXPECT its occurrence under today with actions`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val rule = monthlyRule(card)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf(OccurrenceKey(rule, november30) to true)

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).awaiting.map { it.row.key to it.row.actionable }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense and income await posting EXPECT block total of the expense only`() = runTest(dispatcher) {
        // Prepare
        koin.get<SettingsRepository>().setMainCurrency(dram)
        val card = accounts.create(cardInput)
        monthlyRule(card, amountMinor = 8_000)
        recurringRules.create(
            RecurringOperationInput(
                OperationDetails.Income(card, 50_000, null, null),
                null,
                RecurrenceRule(november30, november30, PeriodUnit.MONTH, 1),
            ),
        )
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = formatAmount(Money(8_000, dram), AmountSign.Minus)

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).timeline.items.filterIsInstance<FeedItem.Awaiting>().single().total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence is skipped EXPECT its row gone and the skip reported`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val rule = monthlyRule(card)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val events = mutableListOf<FeedEvent>()
        backgroundScope.launch { viewModel.events.collect { events += it } }
        advanceUntilIdle()
        val key = OccurrenceKey(rule, november30)
        val expected = Pair(emptyList<FeedItem.Recurring>(), listOf<FeedEvent>(FeedEvent.Skipped(key)))

        // Do
        viewModel.skip(key)
        advanceUntilIdle()
        val actual = Pair((viewModel.state.value as FeedUiState.Content).awaiting, events.toList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN skip is taken back EXPECT the occurrence row is back`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val rule = monthlyRule(card)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val key = OccurrenceKey(rule, november30)
        viewModel.skip(key)
        advanceUntilIdle()
        val expected = listOf(key)

        // Do
        viewModel.unskip(key)
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).awaiting.map { it.row.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence is posted EXPECT it leaves the planned rows and its operation is in today`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val rule = monthlyRule(card)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = emptyList<FeedItem.Recurring>() to listOf(8_000L)

        // Do
        recurringRules.post(rule, november30, OperationInput(november30, OperationDetails.Expense(card, 8_000, null, null), null, emptySet()))
        advanceUntilIdle()
        val content = viewModel.state.value as FeedUiState.Content
        val actual = content.awaiting to content.operationRows.map { it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrences of a repeating and a one-time rule are posted EXPECT recurring mark only on the repeating`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val repeating = monthlyRule(card)
        val oneTime = recurringRules.create(
            RecurringOperationInput(
                OperationDetails.Expense(card, 5_000, null, null),
                null,
                RecurrenceRule(november30, null, PeriodUnit.DAY, 1, count = 1),
            ),
        )
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = mapOf(8_000L to true, 5_000L to false)

        // Do
        recurringRules.post(repeating, november30, OperationInput(november30, OperationDetails.Expense(card, 8_000, null, null), null, emptySet()))
        recurringRules.post(oneTime, november30, OperationInput(november30, OperationDetails.Expense(card, 5_000, null, null), null, emptySet()))
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).operationRows
            .associate { it.amount.amountMinor to (it.subtitleIcon != null) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posted operation is deleted EXPECT the occurrence row is back`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val rule = monthlyRule(card)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val posted = recurringRules.post(rule, november30, OperationInput(november30, OperationDetails.Expense(card, 8_000, null, null), null, emptySet()))
        advanceUntilIdle()
        val expected = listOf(OccurrenceKey(rule, november30))

        // Do
        operations.delete(posted)
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).awaiting.map { it.row.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag filter is set EXPECT recurring rows hidden`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        monthlyRule(card)
        val tag = koin.get<app.moneta.core.model.repository.TagRepository>().create(app.moneta.core.model.tag.TagInput("метка", false))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = emptyList<FeedItem.Recurring>()

        // Do
        viewModel.setTag(tag)
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).awaiting

        // Check
        assertEquals(expected, actual)
    }

    private suspend fun createExpensesOnDays(days: Int): AccountId {
        val card = accounts.create(cardInput)
        repeat(days) { day ->
            operations.create(OperationInput(november30.minus(DatePeriod(days = day)), OperationDetails.Expense(card, 100, null, null), null, emptySet()))
        }
        return card
    }

    private fun FeedUiState.page(): Pair<Int, Boolean> = (this as FeedUiState.Content).let { content ->
        content.operationRows.size to content.hasMore
    }

    @Test
    fun `WHEN all time has more days than a page EXPECT first page with more to load`() = runTest(dispatcher) {
        // Prepare
        createExpensesOnDays(101)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = 100 to true

        // Do
        advanceUntilIdle()
        val actual = viewModel.state.value.page()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more is loaded EXPECT the rest of the days and nothing more to load`() = runTest(dispatcher) {
        // Prepare
        createExpensesOnDays(101)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = 101 to false

        // Do
        viewModel.loadMore()
        advanceUntilIdle()
        val actual = viewModel.state.value.page()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN filter changes after more was loaded EXPECT the first page again`() = runTest(dispatcher) {
        // Prepare
        val card = createExpensesOnDays(101)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.loadMore()
        advanceUntilIdle()
        val expected = 100 to true

        // Do
        viewModel.setAccount(card)
        advanceUntilIdle()
        val actual = viewModel.state.value.page()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are no operations at all EXPECT empty title without filters`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = "Операций пока нет"

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).emptyTitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account filter finds nothing in all time EXPECT empty title about filters`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = "Операций по этим фильтрам нет"

        // Do
        viewModel.setAccount(cash)
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).emptyTitle

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN previous month is chosen EXPECT its operations`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        operations.create(OperationInput(october31, OperationDetails.Expense(card, 2_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(2_000L)

        // Do
        viewModel.setMonth(YearMonth(2026, 10))
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).operationRows.map { it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account filter is set EXPECT only operations of that account`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        operations.create(OperationInput(november30, OperationDetails.Expense(cash, 2_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(2_000L)

        // Do
        viewModel.setAccount(cash)
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).operationRows.map { it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the filtered account is gone and back with its operation EXPECT the feed empty and then as before`() = runTest(dispatcher) {
        // Prepare
        val cash = accounts.create(cashInput)
        val id = operations.create(OperationInput(november30, OperationDetails.Expense(cash, 2_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        viewModel.setAccount(cash)
        advanceUntilIdle()
        fun shown() = (viewModel.state.value as FeedUiState.Content).let { it.chips.account to it.operationRows.map { row -> row.amount } }
        val before = shown()
        val expected = emptyList<Money>() to before

        // Do
        operations.delete(id)
        accounts.delete(cash)
        advanceUntilIdle()
        val gone = shown().second
        operations.restore(id)
        advanceUntilIdle()
        val actual = gone to shown()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent category filter is set EXPECT operations of its subcategory are included`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val cafe = categories.create(CategoryInput(food, "Кафе", CategoryKind.EXPENSE, false, null, null))
        val taxi = categories.create(CategoryInput(null, "Такси", CategoryKind.EXPENSE, false, null, null))
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, food, null), null, emptySet()))
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 2_000, cafe, null), null, emptySet()))
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 4_000, taxi, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = setOf(1_000L, 2_000L)

        // Do
        viewModel.setCategory(food)
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).operationRows.map { it.amount.amountMinor }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is created while feed is shown EXPECT it appears in the state`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(3_000L)

        // Do
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 3_000, null, null), null, emptySet()))
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).operationRows.map { it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate appears after the first emission EXPECT foreign currency row gets converted amount`() = runTest(dispatcher) {
        // Prepare
        val usdCard = accounts.create(AccountInput("Карта USD", AccountType.CARD, CurrencyCode("USD"), true, false, 0, LocalDate(2026, 1, 1), null))
        koin.get<SettingsRepository>().setMainCurrency(dram)
        operations.create(OperationInput(november30, OperationDetails.Expense(usdCard, 1_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Money(387_500, dram)

        // Do
        koin.get<ExchangeRateRepository>().upsert(
            ExchangeRateInput(november30, CurrencyCode("USD"), dram, FixedDecimal.parse("387.5"), RateSource.MANUAL),
        )
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).operationRows.single().secondary

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN main currency is not AMD EXPECT foreign row converted through AMD into the main currency`() = runTest(dispatcher) {
        // Prepare
        val euroCard = accounts.create(AccountInput("Карта EUR", AccountType.CARD, CurrencyCode("EUR"), true, false, 0, LocalDate(2026, 1, 1), null))
        koin.get<SettingsRepository>().setMainCurrency(CurrencyCode("USD"))
        operations.create(OperationInput(november30, OperationDetails.Expense(euroCard, 1_000, null, null), null, emptySet()))
        val rates = koin.get<ExchangeRateRepository>()
        rates.upsert(ExchangeRateInput(november30, CurrencyCode("USD"), dram, FixedDecimal.parse("400"), RateSource.MANUAL))
        rates.upsert(ExchangeRateInput(november30, CurrencyCode("EUR"), dram, FixedDecimal.parse("440"), RateSource.MANUAL))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = Money(1_100, CurrencyCode("USD"))

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).operationRows.single().secondary

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is deleted from the feed EXPECT it leaves the days while the other stays`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val removed = operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 2_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(2_000L)

        // Do
        viewModel.delete(removed)
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).operationRows.map { it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN planned operation is deleted from the feed EXPECT planned rows gone`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val future = operations.create(OperationInput(december25, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.delete(future)
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).futureRows

        // Check
        assertEquals(emptyList<PlannedOperation>(), actual)
    }

    @Test
    fun `WHEN deletion is undone EXPECT the operation is back in the days`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.delete(id)
        advanceUntilIdle()
        val expected = listOf(1_000L)

        // Do
        deletion.undo(id)
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).operationRows.map { it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is deleted from the feed EXPECT its id pending in the deletion`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        val viewModel = viewModel()

        // Do
        viewModel.delete(id)
        advanceUntilIdle()

        // Check
        assertEquals(id, deletion.pending.value)
    }

    @Test
    fun `WHEN posted occurrence is skipped EXPECT already posted message and no skip reported`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val rule = monthlyRule(card)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val events = mutableListOf<FeedEvent>()
        backgroundScope.launch { viewModel.events.collect { events += it } }
        advanceUntilIdle()
        recurringRules.post(
            rule, november30, OperationInput(november30, OperationDetails.Expense(card, 5_000, null, null), null, emptySet()),
        )
        val expected = listOf<FeedEvent>(FeedEvent.Message("Уже проведена"))

        // Do
        viewModel.skip(OccurrenceKey(rule, november30))
        advanceUntilIdle()
        val actual = events.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN search text is in a comment EXPECT only that operation and the found line`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), "Кофе у дома", emptySet()))
        operations.create(OperationInput(october31, OperationDetails.Expense(card, 2_000, null, null), "Такси", emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf(1_000L) to FoundLine("Найдено 1", formatAmount(Money(1_000, dram), AmountSign.Minus))

        // Do
        viewModel.setQuery("кофе")
        advanceUntilIdle()
        val state = viewModel.state.value as FeedUiState.Content
        val actual = state.operationRows.map { it.amount.amountMinor } to state.found

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN searching EXPECT no planned rows`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), "Кофе", emptySet()))
        recurringRules.create(
            RecurringOperationInput(
                OperationDetails.Expense(card, 5_000, null, null),
                "Кофе",
                RecurrenceRule(november30, null, PeriodUnit.MONTH, 1),
            ),
        )
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = emptyList<FeedItem.Recurring>()

        // Do
        viewModel.setQuery("кофе")
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).awaiting

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN searching EXPECT the cards of planned occurrences kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val rule = recurringRules.create(
            RecurringOperationInput(
                OperationDetails.Expense(card, 5_000, null, null),
                "Кофе",
                RecurrenceRule(november30, null, PeriodUnit.MONTH, 1),
            ),
        )
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = OccurrenceKey(rule, november30)

        // Do
        viewModel.setQuery("такси")
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).occurrences.keys

        // Check
        assertContains(actual, expected)
    }

    @Test
    fun `WHEN chips are reset EXPECT the search kept and the account filter gone`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        viewModel.setAccount(card)
        viewModel.setQuery("кофе")
        advanceUntilIdle()
        val expected = FeedFilter(query = "кофе")

        // Do
        viewModel.resetChips()
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).filter

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is filtered EXPECT no found line`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected: FoundLine? = null

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).found

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending takes an envelope below zero EXPECT the envelope line on its latest expense`() = runTest(dispatcher) {
        // Prepare
        val settings = koin.get<SettingsRepository>()
        settings.setMainCurrency(dram)
        settings.setBudgetStartMonth(YearMonth(2026, 11))
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        koin.get<BudgetRepository>().setAllocations(listOf(AllocationChange(food, YearMonth(2026, 11), Money(1_500, dram))))
        operations.create(OperationInput(LocalDate(2026, 11, 10), OperationDetails.Expense(card, 1_000, food, null), null, emptySet()))
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 2_000, food, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf(2_000L to "конверт " + formatAmount(Money(-1_500, dram), AmountSign.Auto), 1_000L to null)

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).operationRows.map { it.amount.amountMinor to it.alert }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account is chosen in the side panel EXPECT the feed filtered by it`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        operations.create(OperationInput(november30, OperationDetails.Expense(cash, 2_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(2_000L)

        // Do
        requests.toggleAccount(cash)
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).operationRows.map { it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account is chosen twice in the side panel EXPECT the whole feed`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        operations.create(OperationInput(november30, OperationDetails.Expense(cash, 2_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = 2

        // Do
        requests.toggleAccount(cash)
        advanceUntilIdle()
        requests.toggleAccount(cash)
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).operationRows.map { it.amount.amountMinor }.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the chips are reset EXPECT no account left in the side panel`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        operations.create(OperationInput(november30, OperationDetails.Expense(cash, 2_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = null to 2

        // Do
        requests.toggleAccount(cash)
        advanceUntilIdle()
        viewModel.resetChips()
        advanceUntilIdle()
        val actual = requests.account.value to (viewModel.state.value as FeedUiState.Content).operationRows.map { it.amount.amountMinor }.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account is chosen by the chip of the feed EXPECT the side panel told`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        operations.create(OperationInput(november30, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        operations.create(OperationInput(november30, OperationDetails.Expense(cash, 2_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = card

        // Do
        viewModel.setAccount(card)
        advanceUntilIdle()
        val actual = requests.account.value

        // Check
        assertEquals(expected, actual)
    }
}
