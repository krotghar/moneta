package app.moneta.feature.operations.entry

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.feature.operations.entry.debt.DebtEntryTarget
import app.moneta.feature.operations.entry.debt.DebtEntryUiState
import app.moneta.feature.operations.entry.debt.DebtEntryViewModel
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.rates.AmountPrefill
import app.moneta.core.rates.BankRatesRefresher
import app.moneta.core.rates.BankRefreshResult
import app.moneta.core.rates.Conversion
import app.moneta.core.rates.PrefillDirection
import app.moneta.core.rates.PrefillResult
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RateTable
import app.moneta.feature.operations.deletion.RepositoryOperationDeletion
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import org.koin.dsl.module

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val today = LocalDate(2026, 11, 30)
private val cardInput = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, today, null)
private val fixedClock = object : Clock {
    override fun now(): Instant = Instant.parse("2026-11-30T12:00:00Z")
}
private val noBankRefresher = object : BankRatesRefresher {
    override suspend fun refresh(): BankRefreshResult = BankRefreshResult.NothingToTrack

    override suspend fun refreshIfStale(): BankRefreshResult = BankRefreshResult.NothingToTrack
}
private val planDate = LocalDate(2026, 11, 28)
private val tomorrow = LocalDate(2026, 12, 1)
private val nextMonth = LocalDate(2026, 12, 28)
private val monthly = RecurrenceRule(planDate, null, PeriodUnit.MONTH, 1)
private val noPrefill = object : AmountPrefill {
    override suspend fun prefill(accountId: AccountId, original: Money, date: LocalDate, direction: PrefillDirection): PrefillResult =
        PrefillResult.MissingRate(original.currency, date)
}
private val noRates = object : RateConverter {
    override suspend fun convert(amount: Money, target: CurrencyCode, date: LocalDate): Conversion =
        Conversion.MissingRate(amount.currency, date)

    override suspend fun table(currencies: Set<CurrencyCode>, until: LocalDate): RateTable =
        throw UnsupportedOperationException("not used by the entry screen")
}

@OptIn(ExperimentalCoroutinesApi::class)
class PostedOperationDateTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@PostedOperationDateTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val fixedToday = module { single<TodaySource> { TodaySource { flowOf(today) } } }
    private val application = koinApplication { modules(databaseModule(platform), fixedToday) }
    private val accounts = application.koin.get<AccountRepository>()
    private val categories = application.koin.get<CategoryRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val recurring = application.koin.get<RecurringOperationRepository>()
    private val payees = application.koin.get<PayeeRepository>()
    private val tags = application.koin.get<TagRepository>()
    private val goals = application.koin.get<SavingsGoalRepository>()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val deletion = RepositoryOperationDeletion(operations, recurring, scope)
    private val undo = UndoHistory()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
        application.close()
    }

    private val planner = RecurringPlanner(recurring, { flowOf(today) })

    private suspend fun postedRent(card: AccountId): OperationId {
        val details = OperationDetails.Expense(card, 1_200_000, null, null)
        val rule = recurring.create(RecurringOperationInput(details, null, monthly))
        return recurring.post(rule, planDate, OperationInput(planDate, details, null, emptySet()))
    }

    private fun TestScope.moveTo(id: OperationId, date: LocalDate) {
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, noRates, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setDate(date)
        viewModel.save()
        advanceUntilIdle()
    }

    private suspend fun balance(asOf: LocalDate): Long = accounts.observeBalances(asOf).first().single().balance.amountMinor

    /** The balance today, the balance when the new date comes, and the payments of November and December that wait. */
    private suspend fun outcome(date: LocalDate) =
        Triple(balance(today), balance(date), planner.observe { nextMonth }.first().expected.map { it.date })

    @Test
    fun `WHEN a posted payment moves to tomorrow EXPECT it kept as it was`() = runTest(dispatcher) {
        // Prepare
        val id = postedRent(accounts.create(cardInput))
        val expected = Triple(-1_200_000L, -1_200_000L, listOf(nextMonth))

        // Do
        moveTo(id, tomorrow)
        val actual = outcome(tomorrow)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a posted payment moves to the day of the next one EXPECT it kept as it was`() = runTest(dispatcher) {
        // Prepare
        val id = postedRent(accounts.create(cardInput))
        val expected = Triple(-1_200_000L, -1_200_000L, listOf(nextMonth))

        // Do
        moveTo(id, nextMonth)
        val actual = outcome(nextMonth)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a posted payment moves to an earlier day EXPECT it moved`() = runTest(dispatcher) {
        // Prepare
        val id = postedRent(accounts.create(cardInput))
        val expected = LocalDate(2026, 11, 27)

        // Do
        moveTo(id, LocalDate(2026, 11, 27))
        val actual = operations.observeOperation(id).first()?.date

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an ordinary expense moves to tomorrow EXPECT it to wait and count nothing`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 1_200_000, null, null), null, emptySet()))
        val expected = Triple(0L, 0L, listOf(tomorrow))

        // Do
        moveTo(id, tomorrow)
        val actual = outcome(tomorrow)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a payment already moved to a day ahead is edited EXPECT the edit saved`() = runTest(dispatcher) {
        // Prepare
        val id = postedRent(accounts.create(cardInput))
        val stored = operations.observeOperation(id).first()!!
        operations.update(id, OperationInput(tomorrow, stored.details, null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, noRates, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = tomorrow to "аренда"

        // Do
        viewModel.setComment("аренда")
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperation(id).first()?.let { it.date to it.comment }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the calendar opens EXPECT no days ahead for a posted payment only`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val posted = postedRent(card)
        val plain = operations.create(OperationInput(today, OperationDetails.Expense(card, 1_200_000, null, null), null, emptySet()))
        val expected = listOf(today, null)

        // Do
        val actual = listOf(posted, plain).map { id ->
            val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, noRates, fixedClock, deletion, noPrefill, noBankRefresher)
            backgroundScope.launch { viewModel.state.collect {} }
            advanceUntilIdle()
            (viewModel.state.value as EntryUiState.Ready).lastDay
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the calendar of a debt opens EXPECT no days ahead for a posted one only`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val details = OperationDetails.Debt(card, 5_000, DebtDirection.GIVEN, payees.create("Арам"))
        val rule = recurring.create(RecurringOperationInput(details, null, monthly))
        val posted = recurring.post(rule, planDate, OperationInput(planDate, details, null, emptySet()))
        val plain = operations.create(OperationInput(today, details, null, emptySet()))
        val expected = listOf(today, null)

        // Do
        val actual = listOf(posted, plain).map { id ->
            val viewModel = DebtEntryViewModel(DebtEntryTarget.Edit(id), operations, recurring, accounts, categories, payees, { flowOf(today) }, deletion, noPrefill)
            backgroundScope.launch { viewModel.state.collect {} }
            advanceUntilIdle()
            (viewModel.state.value as DebtEntryUiState.Ready).lastDay
        }

        // Check
        assertEquals(expected, actual)
    }
}
