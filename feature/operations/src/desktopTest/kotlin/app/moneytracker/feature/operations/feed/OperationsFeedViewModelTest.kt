package app.moneytracker.feature.operations.feed

import app.moneytracker.core.model.account.AccountId
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.rate.ExchangeRateInput
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.rates.di.ratesModule
import app.moneytracker.feature.operations.deletion.RepositoryOperationDeletion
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
            MoneyTrackerDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform), ratesModule) }
    private val koin = application.koin
    private val accounts = koin.get<AccountRepository>()
    private val categories = koin.get<CategoryRepository>()
    private val operations = koin.get<OperationRepository>()
    private val deletion = RepositoryOperationDeletion(operations, CoroutineScope(SupervisorJob() + dispatcher))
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

    private fun viewModel(day: Flow<LocalDate> = flowOf(LocalDate(2026, 11, 30))) = OperationsFeedViewModel(
        operations = operations,
        accounts = accounts,
        categories = categories,
        payees = koin.get(),
        tags = koin.get(),
        settings = koin.get(),
        exchangeRates = koin.get(),
        rateConverter = koin.get(),
        clock = clock,
        planned = NoPlannedOperations,
        today = { day },
        deletion = deletion,
    )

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
        val actual = (viewModel.state.value as FeedUiState.Content).days.flatMap { it.rows }.map { it.amount.amountMinor }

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
        val actual = (viewModel.state.value as FeedUiState.Content).days.flatMap { it.rows }.map { it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations are dated after today EXPECT planned block lists them nearest first with their total`() = runTest(dispatcher) {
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
        val expected = Triple("Запланировано · 2", listOf(salary, later), formatAmount(Money(250_000, dram), AmountSign.Auto))

        // Do
        advanceUntilIdle()
        val planned = (viewModel.state.value as FeedUiState.Content).planned
        val actual = Triple(planned?.title, planned?.rows?.map { it.operationId }, planned?.total)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the date of a planned operation comes EXPECT it moves from the planned block to the days`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        operations.create(OperationInput(december25, OperationDetails.Income(card, 300_000, null, null), null, emptySet()))
        val currentDay = MutableStateFlow(november30)
        val viewModel = viewModel(currentDay)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = null to listOf(300_000L)

        // Do
        currentDay.value = december25
        advanceUntilIdle()
        val content = viewModel.state.value as FeedUiState.Content
        val actual = content.planned to content.days.flatMap { it.rows }.map { it.amount.amountMinor }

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
        content.days.sumOf { it.rows.size } to content.hasMore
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
        val actual = (viewModel.state.value as FeedUiState.Content).days.flatMap { it.rows }.map { it.amount.amountMinor }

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
        val actual = (viewModel.state.value as FeedUiState.Content).days.flatMap { it.rows }.map { it.amount.amountMinor }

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
        val actual = (viewModel.state.value as FeedUiState.Content).days.flatMap { it.rows }.map { it.amount.amountMinor }.toSet()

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
        val actual = (viewModel.state.value as FeedUiState.Content).days.flatMap { it.rows }.map { it.amount.amountMinor }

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
        val actual = (viewModel.state.value as FeedUiState.Content).days.single().rows.single().secondary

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
        val actual = (viewModel.state.value as FeedUiState.Content).days.single().rows.single().secondary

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
        val actual = (viewModel.state.value as FeedUiState.Content).days.flatMap { it.rows }.map { it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN planned operation is deleted from the feed EXPECT planned block gone`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val future = operations.create(OperationInput(december25, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.delete(future)
        advanceUntilIdle()
        val actual = (viewModel.state.value as FeedUiState.Content).planned

        // Check
        assertNull(actual)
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
        val actual = (viewModel.state.value as FeedUiState.Content).days.flatMap { it.rows }.map { it.amount.amountMinor }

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
}
