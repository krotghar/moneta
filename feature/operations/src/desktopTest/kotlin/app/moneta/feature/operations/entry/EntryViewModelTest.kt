package app.moneta.feature.operations.entry

import app.moneta.feature.operations.entry.debt.DebtEntryViewModel
import app.moneta.feature.operations.entry.debt.DebtEntryTarget
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.DefaultAccountPreference
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.toInput
import app.moneta.feature.operations.entry.logic.SaveWay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.PaymentSystem
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.rate.BankRateType
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.feature.operations.entry.logic.GoalOptionUi
import app.moneta.feature.operations.entry.logic.GoalRowUi
import app.moneta.core.rates.AmountPrefill
import app.moneta.core.rates.BankRatesRefresher
import app.moneta.core.rates.BankRefreshResult
import app.moneta.core.rates.Conversion
import app.moneta.core.rates.Prefill
import app.moneta.core.rates.PrefillDirection
import app.moneta.core.rates.PrefillResult
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RateTable
import app.moneta.feature.operations.deletion.RepositoryOperationDeletion
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.entry.logic.EnvelopeLineUi
import app.moneta.feature.operations.picker.PayeePick
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import app.moneta.feature.operations.entry.logic.EntryDraft
import app.moneta.feature.operations.entry.logic.AmountExpression
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.koin.dsl.koinApplication

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val today = LocalDate(2026, 11, 30)
private val cardInput = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, today, null)
private val cashInput = AccountInput("Cash", AccountType.CASH, AMD, true, false, 0, today, null)
private val depositInput = AccountInput("Deposit", AccountType.DEPOSIT, AMD, false, false, 0, today, null)
private val usdInput = AccountInput("USD card", AccountType.CARD, USD, true, false, 0, today, null)
private val JPY = CurrencyCode("JPY")
private val jpyInput = AccountInput("JPY card", AccountType.CARD, JPY, true, false, 0, today, null)
private val tripGoal = SavingsGoalInput("Trip", 2_000_000, null)
private val repairGoal = SavingsGoalInput("Repair", 3_000_000, null)
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val taxiInput = CategoryInput(null, "Taxi", CategoryKind.EXPENSE, false, null, null)
private val healthInput = CategoryInput(null, "Health", CategoryKind.EXPENSE, false, null, null)
private val planDate = LocalDate(2026, 11, 28)
private val futureDate = LocalDate(2026, 12, 5)
private val november = YearMonth(2026, 11)
private val laterDate = LocalDate(2026, 12, 12)
private val rentRule = RecurrenceRule(LocalDate(2026, 10, 28), null, PeriodUnit.MONTH, 1)
private val fixedClock = object : Clock {
    override fun now(): Instant = Instant.parse("2026-11-30T12:00:00Z")
}

private val dayRateResult = Money(777_00, AMD)
private val rateConverter = object : RateConverter {
    override suspend fun convert(amount: Money, target: CurrencyCode, date: LocalDate): Conversion =
        Conversion.Converted(dayRateResult, emptyList())

    override suspend fun table(currencies: Set<CurrencyCode>, until: LocalDate): RateTable =
        throw UnsupportedOperationException("not used by the entry screen")
}

private val noPrefill = object : AmountPrefill {
    override suspend fun prefill(accountId: AccountId, original: Money, date: LocalDate, direction: PrefillDirection): PrefillResult =
        PrefillResult.MissingRate(original.currency, date)
}
private val noBankRefresher = object : BankRatesRefresher {
    override suspend fun refresh(): BankRefreshResult = BankRefreshResult.NothingToTrack

    override suspend fun refreshIfStale(): BankRefreshResult = BankRefreshResult.NothingToTrack
}

private data class PrefillCall(val accountId: AccountId, val original: Money, val date: LocalDate, val direction: PrefillDirection)

/** Answers by the non-cash rate of Ardshinbank: 389 ֏ for a dollar, unless told otherwise. */
private class RecordingPrefill(private val answer: ((Money) -> PrefillResult)? = null) : AmountPrefill {
    val calls = mutableListOf<PrefillCall>()

    override suspend fun prefill(accountId: AccountId, original: Money, date: LocalDate, direction: PrefillDirection): PrefillResult {
        calls += PrefillCall(accountId, original, date, direction)
        return answer?.invoke(original) ?: PrefillResult.Ready(
            Prefill(Money(original.amountMinor * 389, AMD), ConversionSource.BANK_NONCASH, Bank.ARDSHINBANK, BankRateType.NONCASH, date, false),
        )
    }
}

private class CountingBankRefresher : BankRatesRefresher {
    var calls = 0

    override suspend fun refresh(): BankRefreshResult = BankRefreshResult.NothingToTrack

    override suspend fun refreshIfStale(): BankRefreshResult {
        calls++
        return BankRefreshResult.UpToDate
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class EntryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@EntryViewModelTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val accounts = application.koin.get<AccountRepository>()
    private val categories = application.koin.get<CategoryRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val recurring = application.koin.get<RecurringOperationRepository>()
    private val payees = application.koin.get<PayeeRepository>()
    private val tags = application.koin.get<TagRepository>()
    private val deletion = RepositoryOperationDeletion(operations, recurring, CoroutineScope(SupervisorJob() + dispatcher))
    private val settings = application.koin.get<SettingsRepository>()
    private val allocations = application.koin.get<BudgetRepository>()
    private val planner = RecurringPlanner(application.koin.get(), { flowOf(today) })
    private val goals = application.koin.get<SavingsGoalRepository>()
    private val budget = BudgetService(
        settings = settings,
        accounts = accounts,
        categories = categories,
        operations = operations,
        budget = allocations,
        rates = application.koin.get(),
        expectedRecurring = PlannerExpectedRecurring(planner, accounts),
        recurringPlanner = planner,
        today = { flowOf(today) },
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
    fun `WHEN new entry opened EXPECT first budget account and no category selected`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        accounts.create(cashInput)
        categories.create(foodInput)
        categories.create(taxiInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = card to null

        // Do
        advanceUntilIdle()
        val ready = viewModel.state.value as EntryUiState.Ready
        val actual = ready.fromAccounts.single { it.selected }.id to ready.selectedCategoryKey

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the kind of a new operation is switched EXPECT nothing to lose`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        accounts.create(cardInput.copy(name = "Наличные"))
        val payee = payees.create("Работодатель")
        operations.create(OperationInput(today, OperationDetails.Income(card, 100, null, payee), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = List(4) { false } + true

        // Do
        val actual = listOf(EntryKind.Income, EntryKind.Transfer, EntryKind.Expense, EntryKind.Income).map {
            viewModel.setKind(it)
            advanceUntilIdle()
            viewModel.edited.value
        } + viewModel.run {
            setComment("Кофе")
            advanceUntilIdle()
            edited.value
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the kind of an existing operation is switched EXPECT it edited`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 100, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = true

        // Do
        viewModel.setKind(EntryKind.Income)
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form starts from a line typed elsewhere EXPECT it to ask before dropping it`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val typed = EntryDraft.empty(today, card, null).copy(amount = AmountExpression(listOf("1500")), comment = "Кофе")
        val viewModel = EntryViewModel(EntryTarget.Drafted(typed), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = true to OperationInput(today, OperationDetails.Expense(card, 150_000, null, null), "Кофе", emptySet())

        // Do
        advanceUntilIdle()
        val edited = viewModel.edited.value
        viewModel.save()
        advanceUntilIdle()
        val saved = operations.observeOperations().first().single()
        val actual = edited to OperationInput(saved.date, saved.details, saved.comment, saved.tagIds)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form starts from an untyped line EXPECT nothing to lose`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.Drafted(EntryDraft.empty(today, card, null)), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = false

        // Do
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN default account chosen EXPECT new entry starts from it`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher, defaultAccount = FixedDefaultAccount(cash))
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = cash

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).fromAccounts.single { it.selected }.id

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN most expenses were on another account EXPECT new entry from it`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        listOf(cash, cash, card).forEach { operations.create(OperationInput(today, OperationDetails.Expense(it, 100_000, null, null), null, emptySet())) }
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = cash

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).fromAccounts.single { it.selected }.id

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing operation opened EXPECT the moment it was recorded and not its date`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val input = OperationInput(planDate, OperationDetails.Expense(card, 1_000, null, null), null, emptySet())
        val id = operations.createAll(listOf(NewOperation(input, null, null, null, createdAt = Instant.parse("2026-11-29T21:05:00Z")))).single()
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = "Записано 30 ноября, 01:05"

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).recorded

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new expense opened on a chosen account with another default EXPECT the chosen account`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.NewOfKind(EntryKind.Expense, cash), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher, defaultAccount = FixedDefaultAccount(card))
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = cash

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).fromAccounts.single { it.selected }.id

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new transfer saved with default account chosen EXPECT transfer from the default account`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.NewOfKind(EntryKind.Transfer), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher, defaultAccount = FixedDefaultAccount(cash))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Transfer(cash, 500_000, card, 500_000, null))

        // Do
        listOf(5, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new transfer opened with a receiving account EXPECT transfer from the default account to it`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.NewOfKind(EntryKind.Transfer, toAccountId = cash), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher, defaultAccount = FixedDefaultAccount(card))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Transfer(card, 500_000, cash, 500_000, null))

        // Do
        listOf(5, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new expense opened on a chosen account EXPECT that account and the expense kind selected`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.NewOfKind(EntryKind.Expense, cash), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = cash to EntryKind.Expense

        // Do
        advanceUntilIdle()
        val ready = viewModel.state.value as EntryUiState.Ready
        val actual = ready.fromAccounts.single { it.selected }.id to ready.kind

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new expense opened on an archived account EXPECT the default account`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val archived = accounts.create(cashInput.copy(archived = true))
        val viewModel = EntryViewModel(EntryTarget.NewOfKind(EntryKind.Expense, archived), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = card

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).fromAccounts.single { it.selected }.id

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new entry opened on income and saved EXPECT income created without category`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        categories.create(foodInput)
        categories.create(CategoryInput(null, "Salary", CategoryKind.INCOME, false, null, null))
        val viewModel = EntryViewModel(EntryTarget.NewOfKind(EntryKind.Income), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Income(card, 500_000, null, null))

        // Do
        listOf(5, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new entry opened on transfer and saved EXPECT transfer to the default target account`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.NewOfKind(EntryKind.Transfer), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Transfer(card, 500_000, cash, 500_000, null))

        // Do
        listOf(5, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount typed and saved EXPECT expense created with default account and without category`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        categories.create(foodInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationInput(today, OperationDetails.Expense(card, 1_840_000, null, null), null, emptySet()))

        // Do
        listOf(1, 8, 4, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { OperationInput(it.date, it.details, it.comment, it.tagIds) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between currencies saved EXPECT both amounts stored`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val usd = accounts.create(usdInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Transfer(usd, 50_000, card, 19_375_000, null))

        // Do
        viewModel.setKind(EntryKind.Transfer)
        viewModel.selectAccount(usd)
        viewModel.selectToAccount(card)
        listOf(5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.focus(AmountSlot.To)
        listOf(1, 9, 3, 7, 5, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between currencies has both amounts EXPECT day rate hint from converter`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val usd = accounts.create(usdInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = "По курсу дня вышло бы 777 ֏"

        // Do
        viewModel.setKind(EntryKind.Transfer)
        viewModel.selectAccount(usd)
        viewModel.selectToAccount(card)
        viewModel.onKey(KeypadKey.Digit(5))
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).dayHint

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from budget to off-budget account saved without choice EXPECT no category`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val deposit = accounts.create(depositInput)
        categories.create(foodInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Transfer(card, 500_000, deposit, 500_000, null))

        // Do
        viewModel.setKind(EntryKind.Transfer)
        viewModel.selectToAccount(deposit)
        listOf(5, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from off-budget to budget account EXPECT category not offered`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val deposit = accounts.create(depositInput)
        categories.create(foodInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = CategoryMode.None

        // Do
        viewModel.setKind(EntryKind.Transfer)
        viewModel.selectAccount(deposit)
        viewModel.selectToAccount(card)
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).categoryMode

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee with own category picked after category chosen by hand EXPECT chosen category kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        val shop = payees.create("Shop")
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, shop), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        val expected = food.value.toString()

        // Do
        viewModel.applyPayee(PayeePick(shop, "Shop"))
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).selectedCategoryKey

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount typed matching past expenses EXPECT no category selected`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        listOf(5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = null

        // Do
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).selectedCategoryKey

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount typed matching past expenses EXPECT matching category first in the grid after the pause`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        listOf(5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(taxi.value.toString(), food.value.toString())

        // Do
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).categoryItems.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN digits typed EXPECT grid order unchanged until 400 ms after the last key`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        listOf(5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(food.value.toString(), taxi.value.toString())

        // Do
        listOf(1, 5, 0, 0).forEach {
            viewModel.onKey(KeypadKey.Digit(it))
            advanceTimeBy(300)
        }
        advanceTimeBy(99)
        val actual = (viewModel.state.value as EntryUiState.Ready).categoryItems.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 400 ms passed after the last digit EXPECT matching category first in the grid`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        listOf(5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(taxi.value.toString(), food.value.toString())

        // Do
        listOf(1, 5, 0, 0).forEach {
            viewModel.onKey(KeypadKey.Digit(it))
            advanceTimeBy(300)
        }
        advanceTimeBy(100)
        runCurrent()
        val actual = (viewModel.state.value as EntryUiState.Ready).categoryItems.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount changed so nothing matches EXPECT usual grid order back after the pause`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        listOf(5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val expected = listOf(food.value.toString(), taxi.value.toString())

        // Do
        viewModel.onKey(KeypadKey.Digit(0))
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).categoryItems.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category chosen by hand and amount typed EXPECT chosen category kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        listOf(5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = food.value.toString()

        // Do
        viewModel.selectCategory(food)
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).selectedCategoryKey

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account changed after the amount EXPECT grid ordered by the new account history at once`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        val health = categories.create(healthInput)
        listOf(5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        operations.create(OperationInput(today, OperationDetails.Expense(cash, 150_000, health, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val expected = listOf(health.value.toString(), food.value.toString(), taxi.value.toString())

        // Do
        viewModel.selectAccount(cash)
        runCurrent()
        val actual = (viewModel.state.value as EntryUiState.Ready).categoryItems.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chosen category deleted and amount typed EXPECT category kept`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val food = categories.create(foodInput)
        categories.create(taxiInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        categories.delete(food)
        advanceUntilIdle()
        val expected = food.value.toString()

        // Do
        viewModel.onKey(KeypadKey.Digit(5))
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).selectedCategoryKey

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited operation changed elsewhere and the edit shown again EXPECT the form loaded anew`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 500_000, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        operations.update(id, OperationInput(today, OperationDetails.Expense(card, 500_000, food, null), null, emptySet()))
        advanceUntilIdle()
        val expected = food.value.toString()

        // Do
        viewModel.refreshIfChanged()
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).selectedCategoryKey

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited operation deleted elsewhere and the edit shown again EXPECT the screen closed`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 500_000, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        operations.delete(id)
        advanceUntilIdle()
        val expected = Unit

        // Do
        viewModel.refreshIfChanged()
        advanceUntilIdle()
        val actual = viewModel.closed.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited operation unchanged and the edit shown again EXPECT the typed amount kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 500_000, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.clearAmount()
        listOf(7, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val expected = (viewModel.state.value as EntryUiState.Ready).from.value

        // Do
        viewModel.refreshIfChanged()
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).from.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing operation edited and amount changed EXPECT its category kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 5_000_000, food, null), null, emptySet()))
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = food.value.toString()

        // Do
        viewModel.clearAmount()
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).selectedCategoryKey

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posting a rule with a changed amount EXPECT rule category kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, food, null), null, rentRule))
        val viewModel = EntryViewModel(EntryTarget.Post(rule, planDate), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = food.value.toString()

        // Do
        viewModel.clearAmount()
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).selectedCategoryKey

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing operation edited and saved EXPECT record updated`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 1_840_000, food, null), "milk", emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationInput(today, OperationDetails.Expense(card, 50_000, food, null), "milk", emptySet())

        // Do
        viewModel.clearAmount()
        listOf(5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperation(id).first()?.let { OperationInput(it.date, it.details, it.comment, it.tagIds) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing operation deleted EXPECT deletion pending, record removed and screen closed`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 1_840_000, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Triple(id, 0, Unit)

        // Do
        viewModel.delete()
        advanceUntilIdle()
        val actual = Triple(deletion.pending.value, operations.observeOperations().first().size, viewModel.closed.first())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved without amount EXPECT message and nothing created`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = "Введите сумму" to 0

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = viewModel.messages.first() to operations.observeOperations().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chosen category was deleted before saving EXPECT understandable message`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val food = categories.create(foodInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        categories.delete(food)
        advanceUntilIdle()
        val expected = "Категория удалена — выберите заново"

        // Do
        viewModel.onKey(KeypadKey.Digit(5))
        viewModel.save()
        advanceUntilIdle()
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chosen payee was merged before saving EXPECT it named, the rest kept and saved with another one`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val gone = payees.create("Shop")
        val shop = payees.create("Магазин")
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        viewModel.applyPayee(PayeePick(gone, "Shop"))
        viewModel.onKey(KeypadKey.Digit(5))
        payees.merge(gone, shop)
        advanceUntilIdle()
        val expected = Triple("Получатель удалён или объединён с другим — выберите заново", 0, OperationDetails.Expense(card, 500, food, shop))

        // Do
        viewModel.save()
        advanceUntilIdle()
        val message = viewModel.messages.first()
        val written = operations.observeOperations().first().size
        viewModel.applyPayee(PayeePick(shop, "Магазин"))
        viewModel.save()
        advanceUntilIdle()
        val actual = Triple(message, written, operations.observeOperations().first().single().details)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chosen account was deleted before saving EXPECT it named, the rest kept and saved with another one`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val gone = accounts.create(cardInput.copy(name = "Старая карта"))
        val food = categories.create(foodInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectAccount(gone)
        viewModel.selectCategory(food)
        viewModel.onKey(KeypadKey.Digit(5))
        accounts.delete(gone)
        advanceUntilIdle()
        val expected = Triple("Счёт удалён — выберите заново", 0, OperationDetails.Expense(card, 500, food, null))

        // Do
        viewModel.save()
        advanceUntilIdle()
        val message = viewModel.messages.first()
        val written = operations.observeOperations().first().size
        viewModel.selectAccount(card)
        viewModel.save()
        advanceUntilIdle()
        val actual = Triple(message, written, operations.observeOperations().first().single().details)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chosen tag was deleted before saving EXPECT it named and dropped, the rest kept and saved`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val gone = tags.create(TagInput("поездка", archived = false))
        val home = tags.create(TagInput("дом", archived = false))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setTags(setOf(gone, home))
        viewModel.onKey(KeypadKey.Digit(5))
        tags.delete(gone)
        advanceUntilIdle()
        val expected = Triple("Метка удалена и снята с операции — сохраните ещё раз", 0, OperationDetails.Expense(card, 500, null, null) to setOf(home))

        // Do
        viewModel.save()
        advanceUntilIdle()
        val message = viewModel.messages.first()
        val written = operations.observeOperations().first().size
        viewModel.save()
        advanceUntilIdle()
        val actual = Triple(message, written, operations.observeOperations().first().single().let { it.details to it.tagIds })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved twice in a row EXPECT one operation and one closed event`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        val closedEvents = mutableListOf<Unit>()
        backgroundScope.launch { viewModel.closed.collect { closedEvents.add(it) } }
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = 1 to 1

        // Do
        viewModel.onKey(KeypadKey.Digit(5))
        viewModel.save()
        viewModel.save()
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().size to closedEvents.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account with fewer minor digits chosen EXPECT typed fraction trimmed on screen`() = runTest(dispatcher) {
        // Prepare
        val usd = accounts.create(usdInput)
        val jpy = accounts.create(jpyInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectAccount(usd)
        listOf(KeypadKey.Digit(7), KeypadKey.Comma, KeypadKey.Digit(9), KeypadKey.Digit(9)).forEach { viewModel.onKey(it) }
        val expected = "7"

        // Do
        viewModel.selectAccount(jpy)
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).from.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new entry opened EXPECT keypad visible`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).keypadVisible

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN existing operation edited and amount changed EXPECT balance changed by the difference`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 5_000_000, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = "баланс ${formatAmount(Money(-150_000, AMD), AmountSign.Auto)}"

        // Do
        viewModel.clearAmount()
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).from.labelEnd

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing operation opened EXPECT keypad hidden`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).keypadVisible

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN keypad opened for existing operation EXPECT keypad visible`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.openKeypad()
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).keypadVisible

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN keypad closed after it was opened EXPECT keypad hidden`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.openKeypad()

        // Do
        viewModel.closeKeypad()
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).keypadVisible

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN field of existing operation focused EXPECT keypad visible`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.focus(AmountSlot.To)
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).keypadVisible

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN original amount typed in foreign currency and saved EXPECT original and prefilled amount with its source`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val prefill = RecordingPrefill()
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(card, 972_500, null, null, Money(2_500, USD), ConversionSource.BANK_NONCASH))

        // Do
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
        assertEquals(1, prefill.calls.size)
    }

    @Test
    fun `WHEN digits typed with pauses shorter than the debounce EXPECT one prefill request`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val prefill = RecordingPrefill()
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCurrency(USD)
        val expected = 1

        // Do
        viewModel.onKey(KeypadKey.Digit(2))
        advanceTimeBy(300)
        viewModel.onKey(KeypadKey.Digit(5))
        advanceUntilIdle()
        val actual = prefill.calls.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN prefill is not due yet EXPECT no request before the debounce passes`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val prefill = RecordingPrefill()
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCurrency(USD)
        val expected = 0

        // Do
        viewModel.onKey(KeypadKey.Digit(2))
        advanceTimeBy(399)
        runCurrent()
        val actual = prefill.calls.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account amount typed by hand then original changed EXPECT manual amount kept with manual source`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(card, 970_000, null, null, Money(25_000, USD), ConversionSource.MANUAL))

        // Do
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        viewModel.focus(AmountSlot.To)
        viewModel.clearAmount()
        listOf(9, 7, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.focus(AmountSlot.From)
        viewModel.onKey(KeypadKey.Digit(0))
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account amount edited by hand and reset EXPECT prefilled amount and its source back`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(card, 972_500, null, null, Money(2_500, USD), ConversionSource.BANK_NONCASH))

        // Do
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        viewModel.focus(AmountSlot.To)
        viewModel.clearAmount()
        viewModel.onKey(KeypadKey.Digit(1))
        viewModel.resetAccountAmount()
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account changed to cash in the account currency EXPECT its amount as the cash expense`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(cash, 972_500, null, null))

        // Do
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        viewModel.selectAccount(cash)
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account changed to a card in the purchase currency EXPECT currency reset to one amount`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val usdCard = accounts.create(usdInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(usdCard, 2_500, null, null))

        // Do
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        viewModel.selectAccount(usdCard)
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate is missing EXPECT empty account amount and save refused with its message`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        categories.create(foodInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = "Введите сумму в валюте счёта"

        // Do
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved operation with original edited without touching the amounts EXPECT no prefill and same original and source`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val details = OperationDetails.Expense(card, 968_750, food, null, Money(2_480, USD), ConversionSource.BANK_CARD)
        val id = operations.create(OperationInput(today, details, null, emptySet()))
        val prefill = RecordingPrefill()
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = details

        // Do
        viewModel.setComment("with comment")
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperation(id).first()?.details

        // Check
        assertEquals(expected, actual)
        assertEquals(emptyList(), prefill.calls)
    }

    @Test
    fun `WHEN income original amount typed EXPECT prefill asked for the income direction`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val prefill = RecordingPrefill()
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(PrefillDirection.INCOME)

        // Do
        viewModel.setKind(EntryKind.Income)
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val actual = prefill.calls.map { it.direction }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has a bank but the answer has no bank rate for today EXPECT one refresh and a second prefill`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        accounts.updateRateSettings(card, Bank.ARDSHINBANK, PaymentSystem.VISA)
        val prefill = RecordingPrefill { original ->
            PrefillResult.Ready(Prefill(Money(original.amountMinor * 387, AMD), ConversionSource.CBA, null, null, today, false))
        }
        val refresher = CountingBankRefresher()
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, refresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(1, 2)

        // Do
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val actual = listOf(refresher.calls, prefill.calls.size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kind switched to transfer and back EXPECT currency reset to the account one`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.selectCurrency(USD)
        viewModel.setKind(EntryKind.Transfer)
        viewModel.setKind(EntryKind.Expense)
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).foreign

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN account changed to cash of another currency than the account EXPECT receipt number as the amount`() = runTest(dispatcher) {
        // Prepare
        accounts.create(usdInput)
        val cash = accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill { original -> PrefillResult.Ready(Prefill(Money(original.amountMinor * 2, USD), ConversionSource.CBA, null, null, today, false)) }, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(cash, 2_500, null, null))

        // Do
        viewModel.selectAccount(accounts.observeAccounts().first().single { it.name == "USD card" }.id)
        viewModel.selectCurrency(CurrencyCode("EUR"))
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        viewModel.selectAccount(cash)
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN original digit added and saved before the new rate arrived EXPECT nothing saved`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        categories.create(foodInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()

        // Do
        viewModel.onKey(KeypadKey.Digit(0))
        viewModel.save()
        advanceTimeBy(100)
        runCurrent()
        val actual = operations.observeOperations().first()

        // Check
        assertEquals(emptyList(), actual)
    }

    @Test
    fun `WHEN saved before the rate arrived EXPECT message to wait or type the account amount`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        categories.create(foodInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = "Ищем курс — подождите или введите сумму в валюте счёта"

        // Do
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceTimeBy(100)
        runCurrent()
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate service fails EXPECT failure line`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val failing = RecordingPrefill { throw IllegalStateException("network") }
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, failing, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = "Не удалось получить курс — введите сумму в валюте счёта"

        // Do
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).foreign?.source?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate service fails and amount saved EXPECT message asking for the account amount`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        categories.create(foodInput)
        val failing = RecordingPrefill { throw IllegalStateException("network") }
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, failing, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = "Введите сумму в валюте счёта"

        // Do
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kind switched between expense and income with foreign amount EXPECT prefill asked again for the other direction`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val prefill = RecordingPrefill()
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(PrefillDirection.EXPENSE, PrefillDirection.INCOME)

        // Do
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        viewModel.setKind(EntryKind.Income)
        advanceUntilIdle()
        val actual = prefill.calls.map { it.direction }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same currency is selected again EXPECT prefilled amount and its source kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(card, 972_500, null, null, Money(2_500, USD), ConversionSource.BANK_NONCASH))

        // Do
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        viewModel.selectCurrency(USD)
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kind switched and saved before the new rate arrived EXPECT nothing saved`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()

        // Do
        viewModel.setKind(EntryKind.Income)
        viewModel.save()
        advanceTimeBy(100)
        runCurrent()
        val actual = operations.observeOperations().first()

        // Check
        assertEquals(emptyList(), actual)
    }

    @Test
    fun `WHEN original amount changed EXPECT account amount empty and searching line right away`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val expected = Pair("", "Ищем курс…")

        // Do
        viewModel.onKey(KeypadKey.Digit(0))
        runCurrent()
        val foreign = requireNotNull((viewModel.state.value as EntryUiState.Ready).foreign)
        val actual = Pair(foreign.account.value, foreign.source?.text)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an answer arrives for an outdated original amount EXPECT it dropped`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        var viewModel: EntryViewModel? = null
        val prefill = RecordingPrefill { original ->
            if (original.amountMinor == 2_500L) viewModel?.onKey(KeypadKey.Digit(0))
            PrefillResult.Ready(Prefill(Money(original.amountMinor * 389, AMD), ConversionSource.BANK_NONCASH, Bank.ARDSHINBANK, BankRateType.NONCASH, today, false))
        }
        viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        val expected = Pair("", "Ищем курс…")

        // Do
        advanceTimeBy(450)
        runCurrent()
        val foreign = requireNotNull((viewModel.state.value as EntryUiState.Ready).foreign)
        val actual = Pair(foreign.account.value, foreign.source?.text)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account changed to cash while the rate is being looked up EXPECT empty amount`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        categories.create(foodInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = "Введите сумму"

        // Do
        viewModel.selectCurrency(USD)
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.selectAccount(cash)
        viewModel.save()
        advanceTimeBy(100)
        runCurrent()
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kind of an imported operation changed EXPECT statement amount kept as manual`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val details = OperationDetails.Expense(card, 968_750, food, null, Money(2_480, USD), ConversionSource.IMPORT)
        val id = operations.create(OperationInput(today, details, null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Triple(968_750L, Money(2_480, USD), ConversionSource.MANUAL)

        // Do
        viewModel.setKind(EntryKind.Income)
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val income = operations.observeOperation(id).first()?.details as OperationDetails.Income
        val actual = Triple(income.amountMinor, income.original, income.conversionSource)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same date is picked for an imported operation EXPECT its amounts and source kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val details = OperationDetails.Expense(card, 968_750, food, null, Money(2_480, USD), ConversionSource.IMPORT)
        val id = operations.create(OperationInput(today, details, null, emptySet()))
        val prefill = RecordingPrefill()
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.setDate(today)
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperation(id).first()?.details

        // Check
        assertEquals(details, actual)
    }

    @Test
    fun `WHEN the date of an imported operation changed EXPECT statement amount kept as manual`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val details = OperationDetails.Expense(card, 968_750, food, null, Money(2_480, USD), ConversionSource.IMPORT)
        val id = operations.create(OperationInput(today, details, null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Expense(card, 968_750, food, null, Money(2_480, USD), ConversionSource.MANUAL)

        // Do
        viewModel.setDate(LocalDate(2026, 11, 29))
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperation(id).first()?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the comment takes the focus on a new operation EXPECT keypad hidden`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.onCommentFocus(true)
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).keypadVisible

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN the keypad is opened after the comment focus EXPECT keypad visible again`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.onCommentFocus(true)

        // Do
        viewModel.openKeypad()
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).keypadVisible

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN the comment loses the focus EXPECT keypad unchanged`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.onCommentFocus(false)
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).keypadVisible

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN accounts row is not expanded EXPECT only budget accounts in the row`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        accounts.create(depositInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf("Card")

        // Do
        val actual = (viewModel.state.value as EntryUiState.Ready).fromAccounts.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the accounts row is expanded EXPECT off-budget accounts in the row`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        accounts.create(depositInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf("Card", "Deposit")

        // Do
        viewModel.expandAccounts()
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).fromAccounts.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an expense with a payee is switched to income and saved EXPECT no payee`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val shop = payees.create("Shop")
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.applyPayee(PayeePick(shop, "Shop"))
        viewModel.setKind(EntryKind.Income)
        listOf(5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = (operations.observeOperations().first().single().details as OperationDetails.Income).payeeId

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN an income with a payee is switched to expense and back EXPECT its payee kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val shop = payees.create("Shop")
        val id = operations.create(OperationInput(today, OperationDetails.Income(card, 50_000, null, shop), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.setKind(EntryKind.Expense)
        viewModel.setKind(EntryKind.Income)
        viewModel.save()
        advanceUntilIdle()
        val actual = (operations.observeOperation(id).first()?.details as OperationDetails.Income).payeeId

        // Check
        assertEquals(shop, actual)
    }

    @Test
    fun `WHEN posted with same amount EXPECT operation linked to rule and occurrence handled`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, food, null), null, rentRule))
        val viewModel = EntryViewModel(EntryTarget.Post(rule, planDate), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Triple(rule, today, setOf(OccurrenceKey(rule, planDate)))

        // Do
        viewModel.save()
        advanceUntilIdle()
        val posted = operations.observeOperations().first().single()
        val actual = Triple(posted.recurringOperationId, posted.date, recurring.observeHandled().first())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount changed and switch off EXPECT rule amount unchanged`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val details = OperationDetails.Expense(card, 1_200_000, food, null)
        val rule = recurring.create(RecurringOperationInput(details, null, rentRule))
        val viewModel = EntryViewModel(EntryTarget.Post(rule, planDate), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = details

        // Do
        viewModel.clearAmount()
        listOf(1, 3, 4, 5, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = recurring.observeRecurringOperation(rule).first()?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount changed and switch on EXPECT rule amount updated`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, food, null), null, rentRule))
        val viewModel = EntryViewModel(EntryTarget.Post(rule, planDate), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Expense(card, 1_345_000, food, null) to 1_345_000L

        // Do
        viewModel.clearAmount()
        listOf(1, 3, 4, 5, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.setRememberAmount(true)
        viewModel.save()
        advanceUntilIdle()
        val actual = recurring.observeRecurringOperation(rule).first()?.details to
            (operations.observeOperations().first().single().details as OperationDetails.Expense).amountMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee of the rule merged and another one chosen with the switch on EXPECT posted and rule amount updated`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val gone = payees.create("Shop")
        val shop = payees.create("Магазин")
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, null, gone), null, rentRule))
        val viewModel = EntryViewModel(EntryTarget.Post(rule, planDate), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.clearAmount()
        viewModel.onKey(KeypadKey.Digit(5))
        viewModel.setRememberAmount(true)
        payees.merge(gone, shop)
        advanceUntilIdle()
        val details = OperationDetails.Expense(card, 500, null, shop)
        val expected = details to details

        // Do
        viewModel.applyPayee(PayeePick(shop, "Магазин"))
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().single().details to recurring.observeRecurringOperation(rule).first()?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rule was moved to a dollar account while it is posted in drams EXPECT its amount kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(usdInput)
        val rent = RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, null, null), null, rentRule)
        val rule = recurring.create(rent)
        val viewModel = EntryViewModel(EntryTarget.Post(rule, planDate), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val moved = OperationDetails.Expense(dollars, 3_000, null, null)
        recurring.update(rule, rent.copy(details = moved))
        advanceUntilIdle()
        val expected = OperationDetails.Expense(card, 500, null, null) to moved

        // Do
        viewModel.clearAmount()
        viewModel.onKey(KeypadKey.Digit(5))
        viewModel.setRememberAmount(true)
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().single().details to recurring.observeRecurringOperation(rule).first()?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee of an open income merged EXPECT the edit and the posting saved with the one it went into`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val gone = payees.create("Shop")
        val shop = payees.create("Магазин")
        val income = OperationDetails.Income(card, 1_200, null, gone)
        val id = operations.create(OperationInput(planDate, income, null, emptySet()))
        val rule = recurring.create(RecurringOperationInput(income, null, rentRule))
        val forms = listOf(EntryTarget.Edit(id), EntryTarget.Post(rule, planDate)).map { target ->
            EntryViewModel(target, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        }
        forms.forEach { form -> backgroundScope.launch { form.state.collect {} } }
        advanceUntilIdle()
        payees.merge(gone, shop)
        advanceUntilIdle()
        val expected = List(2) { "typed" to shop }

        // Do
        forms.forEach { form ->
            form.setComment("typed")
            form.save()
            advanceUntilIdle()
        }
        val actual = operations.observeOperations().first().map { it.comment to (it.details as OperationDetails.Income).payeeId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN switch on and amount typed back to rule amount EXPECT rule not rewritten`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, food, null), null, rentRule))
        val before = requireNotNull(recurring.observeRecurringOperation(rule).first()).meta.updatedAt
        val viewModel = EntryViewModel(EntryTarget.Post(rule, planDate), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = before

        // Do
        viewModel.setRememberAmount(true)
        viewModel.save()
        advanceUntilIdle()
        val actual = requireNotNull(recurring.observeRecurringOperation(rule).first()).meta.updatedAt

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN date changed EXPECT operation date changed and occurrence key keeps plan date`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, food, null), null, rentRule))
        val viewModel = EntryViewModel(EntryTarget.Post(rule, planDate), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val paidOn = LocalDate(2026, 11, 29)
        val expected = paidOn to setOf(OccurrenceKey(rule, planDate))

        // Do
        viewModel.setDate(paidOn)
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().single().date to recurring.observeHandled().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule deleted EXPECT not found`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, food, null), null, rentRule))
        recurring.delete(rule)
        val viewModel = EntryViewModel(EntryTarget.Post(rule, planDate), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = EntryUiState.NotFound

        // Do
        advanceUntilIdle()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence was posted meanwhile EXPECT already posted message, screen closed and one operation`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val details = OperationDetails.Expense(card, 1_200_000, food, null)
        val rule = recurring.create(RecurringOperationInput(details, null, rentRule))
        val viewModel = EntryViewModel(EntryTarget.Post(rule, planDate), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        recurring.post(rule, planDate, OperationInput(today, details, null, emptySet()))
        val closedEvents = mutableListOf<Unit>()
        backgroundScope.launch { viewModel.closed.collect { closedEvents.add(it) } }
        val expected = Triple("Уже проведена", 1, 1)

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = Triple(viewModel.messages.first(), operations.observeOperations().first().size, closedEvents.size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN prefilled from a statement row and saved EXPECT expense with the row account amount date and comment`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val target = EntryTarget.Prefilled(card, EntryKind.Expense, 920_000, LocalDate(2026, 11, 21), "TAXI SERVICE", null)
        val viewModel = EntryViewModel(target, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationInput(LocalDate(2026, 11, 21), OperationDetails.Expense(card, 920_000, null, null), "TAXI SERVICE", emptySet()))

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { OperationInput(it.date, it.details, it.comment, it.tagIds) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN prefilled with a foreign amount and saved EXPECT original amount and bank card source kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val original = Money(799, USD)
        val target = EntryTarget.Prefilled(card, EntryKind.Expense, 310_000, LocalDate(2026, 11, 10), "TEST COFFEE", original)
        val viewModel = EntryViewModel(target, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(card, 310_000, null, null, original, ConversionSource.BANK_CARD))

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN prefilled from a statement row EXPECT no category selected and matching category first in the first state`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        listOf(5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val target = EntryTarget.Prefilled(card, EntryKind.Expense, 150_000, LocalDate(2026, 11, 21), "TAXI SERVICE", null)
        val viewModel = EntryViewModel(target, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        val states = mutableListOf<EntryUiState>()
        backgroundScope.launch { viewModel.state.collect { states += it } }
        val expected = Pair(null, listOf(taxi.value.toString(), food.value.toString()))

        // Do
        advanceUntilIdle()
        val first = states.filterIsInstance<EntryUiState.Ready>().first()
        val actual = Pair(first.selectedCategoryKey, first.categoryItems.map { it.key })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing operation opened EXPECT grid ordered by its amount in the first ready state`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        listOf(5_000_000L, 5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        val states = mutableListOf<EntryUiState>()
        backgroundScope.launch { viewModel.state.collect { states += it } }
        val expected = listOf(taxi.value.toString(), food.value.toString())

        // Do
        advanceUntilIdle()
        val actual = states.filterIsInstance<EntryUiState.Ready>().first().categoryItems.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category tapped and amount typed EXPECT selected category stays in the grid`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val matching = (1..7).map { categories.create(CategoryInput(null, "Match$it", CategoryKind.EXPENSE, false, null, null)) }
        val other = categories.create(CategoryInput(null, "Other", CategoryKind.EXPENSE, false, null, null))
        matching.forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, it, null), null, emptySet())) }
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(other)
        val expected = true

        // Do
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val actual = other.value.toString() in (viewModel.state.value as EntryUiState.Ready).categoryItems.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category tapped EXPECT it first in the grid at once`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        listOf(5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(taxi.value.toString(), food.value.toString())

        // Do
        viewModel.toggleCategory(taxi)
        runCurrent()
        val actual = (viewModel.state.value as EntryUiState.Ready).categoryItems.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category tapped and amount typed EXPECT grid order unchanged after the pause`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        listOf(5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.toggleCategory(food)
        runCurrent()
        val expected = (viewModel.state.value as EntryUiState.Ready).categoryItems.map { it.key }

        // Do
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceTimeBy(400)
        runCurrent()
        val actual = (viewModel.state.value as EntryUiState.Ready).categoryItems.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN second category tapped EXPECT it first and the first one second`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        listOf(5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.toggleCategory(taxi)
        runCurrent()
        val expected = listOf(food.value.toString(), taxi.value.toString())

        // Do
        viewModel.toggleCategory(food)
        runCurrent()
        val actual = (viewModel.state.value as EntryUiState.Ready).categoryItems.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category picked from the full list EXPECT it first and the last tile gone`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val all = (1..8).map { categories.create(CategoryInput(null, "Cat$it", CategoryKind.EXPENSE, false, null, null)) }
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val usual = (viewModel.state.value as EntryUiState.Ready).categoryItems.map { it.key }
        val expected = listOf(all[7].value.toString()) + usual.take(6)

        // Do
        viewModel.selectCategory(all[7])
        runCurrent()
        val actual = (viewModel.state.value as EntryUiState.Ready).categoryItems.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN selected category tapped again EXPECT selection cleared and grid by the amount`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        listOf(5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val expected = Pair(null, listOf(taxi.value.toString(), food.value.toString()))

        // Do
        viewModel.toggleCategory(food)
        advanceUntilIdle()
        val ready = viewModel.state.value as EntryUiState.Ready
        val actual = Pair(ready.selectedCategoryKey, ready.categoryItems.map { it.key })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN selected category picked again from the full list EXPECT it stays selected`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        listOf(5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        advanceUntilIdle()
        val expected = food.value.toString()

        // Do
        viewModel.selectCategory(food)
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).selectedCategoryKey

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kind switched there and back after a category was chosen EXPECT no category and grid by the amount`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        listOf(5_000_000L, 5_000_000L).forEach { operations.create(OperationInput(today, OperationDetails.Expense(card, it, food, null), null, emptySet())) }
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val expected = Pair(null, listOf(taxi.value.toString(), food.value.toString()))

        // Do
        viewModel.setKind(EntryKind.Income)
        advanceUntilIdle()
        viewModel.setKind(EntryKind.Expense)
        advanceUntilIdle()
        val ready = viewModel.state.value as EntryUiState.Ready
        val actual = Pair(ready.selectedCategoryKey, ready.categoryItems.map { it.key })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing operation opened and amount changed EXPECT grid reordered by the amount`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 5_000_000, food, null), null, emptySet()))
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(taxi.value.toString(), food.value.toString())

        // Do
        viewModel.clearAmount()
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).categoryItems.map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN prefilled account is archived EXPECT not found`() = runTest(dispatcher) {
        // Prepare
        val archived = accounts.create(cardInput.copy(archived = true))
        accounts.create(cashInput)
        val target = EntryTarget.Prefilled(archived, EntryKind.Expense, 150_000, LocalDate(2026, 11, 21), null, null)
        val viewModel = EntryViewModel(target, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = EntryUiState.NotFound

        // Do
        advanceUntilIdle()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new expense saved with a date after today EXPECT one-time rule and no operation`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Pair(listOf(OneTimePlan.input(OperationInput(futureDate, OperationDetails.Expense(card, 50_000, null, null), null, emptySet()))), 0)

        // Do
        listOf(5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.setDate(futureDate)
        viewModel.save()
        advanceUntilIdle()
        val actual = Pair(recurring.observeRecurringOperations().first().map { it.toInput() }, operations.observeOperations().first().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft dated after today EXPECT future note and no tags field`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = SaveWay.FUTURE_NOTE to false

        // Do
        viewModel.setDate(futureDate)
        advanceUntilIdle()
        val ready = viewModel.state.value as EntryUiState.Ready
        val actual = ready.futureNote to ready.showTags

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing operation moved after today EXPECT one-time rule with its id and operation deleted`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 50_000, null, null), "milk", emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Pair(listOf(id.value to OneTimePlan.rule(futureDate)), null)

        // Do
        viewModel.setDate(futureDate)
        viewModel.save()
        advanceUntilIdle()
        val actual = Pair(
            recurring.observeRecurringOperations().first().map { it.id.value to it.rule },
            operations.observeOperation(id).first(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation posted from a rule moved after today EXPECT refusal and it stays as it was`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, null, null), null, rentRule))
        val id = recurring.post(rule, planDate, OperationInput(planDate, OperationDetails.Expense(card, 1_200_000, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Triple(SaveWay.FUTURE_MOVE_MESSAGE, planDate, setOf(OccurrenceKey(rule, planDate)))

        // Do
        viewModel.setDate(futureDate)
        viewModel.save()
        advanceUntilIdle()
        val actual = Triple(
            viewModel.messages.first(),
            operations.observeOperation(id).first()?.date,
            recurring.observeHandled().first(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN repeating rule posted with a date after today EXPECT refusal message and nothing posted`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, null, null), null, rentRule))
        val viewModel = EntryViewModel(EntryTarget.Post(rule, planDate), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = SaveWay.FUTURE_POST_MESSAGE to 0

        // Do
        viewModel.setDate(futureDate)
        viewModel.save()
        advanceUntilIdle()
        val actual = viewModel.messages.first() to operations.observeOperations().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one-time rule edited to another date after today EXPECT rule moved and nothing posted`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val details = OperationDetails.Expense(card, 50_000, null, null)
        val rule = recurring.create(RecurringOperationInput(details, null, OneTimePlan.rule(futureDate)))
        val viewModel = EntryViewModel(EntryTarget.Post(rule, futureDate, editPlanned = true), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Pair(OneTimePlan.rule(laterDate), 0)

        // Do
        viewModel.setDate(laterDate)
        viewModel.save()
        advanceUntilIdle()
        val actual = Pair(recurring.observeRecurringOperation(rule).first()?.rule, operations.observeOperations().first().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an older monthly rule of one occurrence is edited EXPECT the same single date with the new amount and nothing posted`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val once = RecurrenceRule(futureDate, null, PeriodUnit.MONTH, 1, count = 1)
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 50_000, null, null), null, once))
        val viewModel = EntryViewModel(EntryTarget.Post(rule, futureDate, editPlanned = true), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Triple(OneTimePlan.rule(futureDate), OperationDetails.Expense(card, 150_000, null, null), 0)

        // Do
        viewModel.clearAmount()
        listOf(1, 5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val saved = recurring.observeRecurringOperation(rule).first()
        val actual = Triple(saved?.rule, saved?.details, operations.observeOperations().first().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one-time rule edited EXPECT draft on its planned date and planned title`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 50_000, null, null), null, OneTimePlan.rule(futureDate)))
        val viewModel = EntryViewModel(EntryTarget.Post(rule, futureDate, editPlanned = true), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = futureDate to "Запланированная операция"

        // Do
        advanceUntilIdle()
        val ready = viewModel.state.value as EntryUiState.Ready
        val actual = ready.date to ready.title

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN overdue one-time rule posted EXPECT operation on its planned date linked to the rule`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 50_000, null, null), null, OneTimePlan.rule(planDate)))
        val viewModel = EntryViewModel(EntryTarget.Post(rule, planDate), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Triple(planDate, rule, setOf(OccurrenceKey(rule, planDate)))

        // Do
        viewModel.save()
        advanceUntilIdle()
        val posted = operations.observeOperations().first().single()
        val actual = Triple(posted.date, posted.recurringOperationId, recurring.observeHandled().first())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount typed with a category EXPECT the envelope after saving`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val food = categories.create(foodInput)
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        allocations.setAllocations(listOf(AllocationChange(food, november, Money(1_000_000, AMD))))
        val viewModel = EntryViewModel(
            EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill,
            noBankRefresher, budget = budget,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        val expected = EnvelopeLineUi("конверт «Food»", formatAmount(Money(700_000, AMD), AmountSign.Auto), negative = false)

        // Do
        listOf(3, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).from.envelope

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the group chosen has no money of its own EXPECT the minus at once though its subcategory has some`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val food = categories.create(foodInput)
        val cafe = categories.create(foodInput.copy(name = "Cafe", parentId = food))
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        allocations.setAllocations(listOf(AllocationChange(cafe, november, Money(1_000_000, AMD))))
        val viewModel = EntryViewModel(
            EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill,
            noBankRefresher, budget = budget,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        val expected = EnvelopeLineUi("конверт «Food» · перерасход", formatAmount(Money(-100_000, AMD), AmountSign.Auto), negative = true)

        // Do
        listOf(1, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).from.envelope

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the group chosen covered its subcategory EXPECT what is left of its own money less the amount`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val cafe = categories.create(foodInput.copy(name = "Cafe", parentId = food))
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        allocations.setAllocations(listOf(AllocationChange(food, november, Money(1_000_000, AMD))))
        operations.create(OperationInput(today, OperationDetails.Expense(card, 300_000, cafe, null), null, emptySet()))
        val viewModel = EntryViewModel(
            EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill,
            noBankRefresher, budget = budget,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        val expected = EnvelopeLineUi("конверт «Food»", formatAmount(Money(600_000, AMD), AmountSign.Auto), negative = false)

        // Do
        listOf(1, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).from.envelope

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a written operation moves to its group EXPECT its amount taken off the own money once`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val cafe = categories.create(foodInput.copy(name = "Cafe", parentId = food))
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        allocations.setAllocations(listOf(AllocationChange(food, november, Money(500_000, AMD)), AllocationChange(cafe, november, Money(1_000_000, AMD))))
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 300_000, cafe, null), null, emptySet()))
        val viewModel = EntryViewModel(
            EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill,
            noBankRefresher, budget = budget,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = EnvelopeLineUi("конверт «Food»", formatAmount(Money(200_000, AMD), AmountSign.Auto), negative = false)

        // Do
        viewModel.selectCategory(food)
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).from.envelope

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the group has no money of its own EXPECT the list and the line under the amount to say the same`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val cafe = categories.create(foodInput.copy(name = "Cafe", parentId = food))
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        allocations.setAllocations(listOf(AllocationChange(food, november, Money(0, AMD)), AllocationChange(cafe, november, Money(1_000_000, AMD))))
        operations.create(OperationInput(today, OperationDetails.Expense(card, 300_000, cafe, null), null, emptySet()))
        val viewModel = EntryViewModel(
            EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill,
            noBankRefresher, budget = budget,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        val left = Money(-100_000, AMD)
        val expected = left to formatAmount(left, AmountSign.Auto)

        // Do
        listOf(1, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val ready = viewModel.state.value as EntryUiState.Ready
        val actual = ready.envelopes[food.value.toString()] to ready.from.envelope?.amount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the group has money of its own EXPECT the list and the line under the amount to say the same`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val cafe = categories.create(foodInput.copy(name = "Cafe", parentId = food))
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        allocations.setAllocations(listOf(AllocationChange(food, november, Money(500_000, AMD)), AllocationChange(cafe, november, Money(1_000_000, AMD))))
        operations.create(OperationInput(today, OperationDetails.Expense(card, 300_000, cafe, null), null, emptySet()))
        val viewModel = EntryViewModel(
            EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill,
            noBankRefresher, budget = budget,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        val left = Money(400_000, AMD)
        val expected = left to formatAmount(left, AmountSign.Auto)

        // Do
        listOf(1, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val ready = viewModel.state.value as EntryUiState.Ready
        val actual = ready.envelopes[food.value.toString()] to ready.from.envelope?.amount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a part of the own money covered a subcategory EXPECT the list and the line under the amount to say the same`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val cafe = categories.create(foodInput.copy(name = "Cafe", parentId = food))
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        allocations.setAllocations(listOf(AllocationChange(food, november, Money(500_000, AMD)), AllocationChange(cafe, november, Money(100_000, AMD))))
        operations.create(OperationInput(today, OperationDetails.Expense(card, 300_000, cafe, null), null, emptySet()))
        val viewModel = EntryViewModel(
            EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill,
            noBankRefresher, budget = budget,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        val left = Money(200_000, AMD)
        val expected = left to formatAmount(left, AmountSign.Auto)

        // Do
        listOf(1, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val ready = viewModel.state.value as EntryUiState.Ready
        val actual = ready.envelopes[food.value.toString()] to ready.from.envelope?.amount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule posted EXPECT the envelopes with its amount counted in`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        allocations.setAllocations(listOf(AllocationChange(food, november, Money(1_000_000, AMD))))
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 300_000, food, null), null, rentRule))
        val viewModel = EntryViewModel(
            EntryTarget.Post(rule, planDate), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill,
            noBankRefresher, budget = budget,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = Money(700_000, AMD) to null

        // Do
        advanceUntilIdle()
        val ready = viewModel.state.value as EntryUiState.Ready
        val actual = ready.envelopes[food.value.toString()] to ready.from.envelope

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt is given from an envelope EXPECT the envelope after it`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val food = categories.create(foodInput)
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        allocations.setAllocations(listOf(AllocationChange(food, november, Money(1_000_000, AMD))))
        val viewModel = DebtEntryViewModel(
            DebtEntryTarget.New(), operations, recurring, accounts, categories, payees, { flowOf(today) }, deletion, noPrefill, budget = budget,
        )
        val left = mutableListOf<Map<String, Money>>()
        val counting = launch { viewModel.envelopesLeft.collect { left += it } }
        advanceUntilIdle()
        val expected = Money(-500_000, AMD)

        // Do
        viewModel.selectCategory(food)
        listOf(1, 5, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        counting.cancel()
        val actual = left.last()[food.value.toString()]

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing operation opened EXPECT its amount counted in the envelope once`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        allocations.setAllocations(listOf(AllocationChange(food, november, Money(1_000_000, AMD))))
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 300_000, food, null), null, emptySet()))
        val viewModel = EntryViewModel(
            EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill,
            noBankRefresher, budget = budget,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = EnvelopeLineUi("конверт «Food»", formatAmount(Money(700_000, AMD), AmountSign.Auto), negative = false)

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).from.envelope

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN date moved to the next month EXPECT the envelope of that month without the draft`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val food = categories.create(foodInput)
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        allocations.setAllocations(listOf(AllocationChange(food, november, Money(1_000_000, AMD))))
        val viewModel = EntryViewModel(
            EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill,
            noBankRefresher, budget = budget,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        listOf(3, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val expected = EnvelopeLineUi("конверт «Food» в декабре", formatAmount(Money(1_000_000, AMD), AmountSign.Auto), negative = false)

        // Do
        viewModel.setDate(futureDate)
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).from.envelope

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget is not set up EXPECT ready screen without the envelope row`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = EntryViewModel(
            EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill,
            noBankRefresher, budget = budget,
        )
        backgroundScope.launch { viewModel.state.collect {} }

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).from.envelope

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN a rule is posted EXPECT no envelope row`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, food, null), null, rentRule))
        val viewModel = EntryViewModel(
            EntryTarget.Post(rule, planDate), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion,
            noPrefill, noBankRefresher, budget = budget,
        )
        backgroundScope.launch { viewModel.state.collect {} }

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).from.envelope

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN transfer to an account with one goal saved EXPECT the transfer fills that goal`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val deposit = accounts.create(depositInput)
        val trip = goals.create(deposit, tripGoal)
        val viewModel = EntryViewModel(
            EntryTarget.NewOfKind(EntryKind.Transfer, card), operations, recurring, accounts, categories, payees, tags, rateConverter,
            fixedClock, deletion, noPrefill, noBankRefresher, goals = goals,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectToAccount(deposit)
        listOf(5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val expected = trip

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = goals.goalOf(operations.observeOperations().first().single().id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer opened for a goal EXPECT it chosen and nothing to lose on closing`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val deposit = accounts.create(depositInput)
        goals.create(deposit, tripGoal)
        val repair = goals.create(deposit, repairGoal)
        val viewModel = EntryViewModel(
            EntryTarget.NewOfKind(EntryKind.Transfer, card, deposit, goalId = repair), operations, recurring, accounts, categories, payees, tags, rateConverter,
            fixedClock, deletion, noPrefill, noBankRefresher, goals = goals,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = repair to false

        // Do
        advanceUntilIdle()
        val chosen = (viewModel.state.value as EntryUiState.Ready).goalRow?.options?.single { it.selected }?.goalId
        val actual = chosen to viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another goal picked for a transfer EXPECT the transfer fills the picked goal`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val deposit = accounts.create(depositInput)
        goals.create(deposit, tripGoal)
        val repair = goals.create(deposit, repairGoal)
        val viewModel = EntryViewModel(
            EntryTarget.NewOfKind(EntryKind.Transfer, card), operations, recurring, accounts, categories, payees, tags, rateConverter,
            fixedClock, deletion, noPrefill, noBankRefresher, goals = goals,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectToAccount(deposit)
        listOf(5, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val expected = repair

        // Do
        viewModel.selectGoal(repair)
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = goals.goalOf(operations.observeOperations().first().single().id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an old transfer without goal edited EXPECT it stays outside goals`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val deposit = accounts.create(depositInput)
        goals.create(deposit, tripGoal)
        val id = operations.create(OperationInput(today, OperationDetails.Transfer(card, 500_000, deposit, 500_000, null), null, emptySet()))
        val viewModel = EntryViewModel(
            EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter,
            fixedClock, deletion, noPrefill, noBankRefresher, goals = goals,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = goals.goalOf(id)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN another goal picked and the transfer changed elsewhere EXPECT the stored goal kept on save`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val deposit = accounts.create(depositInput)
        val trip = goals.create(deposit, tripGoal)
        val repair = goals.create(deposit, repairGoal)
        val id = operations.create(OperationInput(today, OperationDetails.Transfer(card, 500_000, deposit, 500_000, null), null, emptySet()))
        goals.link(id, today, trip)
        val viewModel = EntryViewModel(
            EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter,
            fixedClock, deletion, noPrefill, noBankRefresher, goals = goals,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectGoal(repair)
        operations.update(id, OperationInput(today, OperationDetails.Transfer(card, 600_000, deposit, 600_000, null), null, emptySet()))
        advanceUntilIdle()
        val expected = trip

        // Do
        viewModel.refreshIfChanged()
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = goals.goalOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer linked to a closed goal edited EXPECT the link kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val deposit = accounts.create(depositInput)
        val trip = goals.create(deposit, tripGoal)
        val id = operations.create(OperationInput(today, OperationDetails.Transfer(card, 500_000, deposit, 500_000, null), null, emptySet()))
        goals.link(id, today, trip)
        goals.setClosed(trip, true)
        val viewModel = EntryViewModel(
            EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter,
            fixedClock, deletion, noPrefill, noBankRefresher, goals = goals,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = trip

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = goals.goalOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account with goals is in the budget EXPECT no goal row`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val deposit = accounts.create(depositInput)
        goals.create(deposit, tripGoal)
        accounts.update(deposit, depositInput.copy(inBudget = true))
        val viewModel = EntryViewModel(
            EntryTarget.NewOfKind(EntryKind.Transfer, card), operations, recurring, accounts, categories, payees, tags, rateConverter,
            fixedClock, deletion, noPrefill, noBankRefresher, goals = goals,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.selectToAccount(deposit)
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).goalRow

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN a linked transfer edited to unassigned EXPECT the link dropped`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val deposit = accounts.create(depositInput)
        val trip = goals.create(deposit, tripGoal)
        val id = operations.create(OperationInput(today, OperationDetails.Transfer(card, 500_000, deposit, 500_000, null), null, emptySet()))
        goals.link(id, today, trip)
        val viewModel = EntryViewModel(
            EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter,
            fixedClock, deletion, noPrefill, noBankRefresher, goals = goals,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.selectGoal(null)
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = goals.goalOf(id)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN a transfer goes to an account with goals EXPECT goal row with the goal and unassigned money`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val deposit = accounts.create(depositInput.copy(startBalanceMinor = 1_000_000))
        val trip = goals.create(deposit, tripGoal)
        goals.move(today, mapOf(trip to 400_000))
        val viewModel = EntryViewModel(
            EntryTarget.NewOfKind(EntryKind.Transfer, card), operations, recurring, accounts, categories, payees, tags, rateConverter,
            fixedClock, deletion, noPrefill, noBankRefresher, goals = goals,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = GoalRowUi(
            "В цель",
            listOf(
                GoalOptionUi(trip, "Trip", "в цели ${formatAmount(Money(400_000, AMD), AmountSign.Auto)}", selected = true),
                GoalOptionUi(null, "Не разложено", formatAmount(Money(600_000, AMD), AmountSign.Auto), selected = false),
            ),
        )

        // Do
        viewModel.selectToAccount(deposit)
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).goalRow

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tapped inside the amount and digit typed EXPECT it inserted at the tap`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        listOf(1, 2, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(card, 1_520_000, null, null))

        // Do
        viewModel.placeCaret(AmountSlot.From, (viewModel.state.value as EntryUiState.Ready).from.value, 1)
        listOf(5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tapped inside the amount EXPECT the field to show the caret there`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        listOf(1, 2, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val expected = 1

        // Do
        viewModel.placeCaret(AmountSlot.From, (viewModel.state.value as EntryUiState.Ready).from.value, 2)
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).from.caret

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tapped inside an income and digit erased EXPECT the sign not counted`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.NewOfKind(EntryKind.Income), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        listOf(1, 2, 3).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Income(card, 2_300, null, null))

        // Do
        viewModel.placeCaret(AmountSlot.From, (viewModel.state.value as EntryUiState.Ready).from.value, 2)
        viewModel.onKey(KeypadKey.Backspace)
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN field tapped besides the amount EXPECT typing at the end again`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        listOf(1, 2).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        viewModel.placeCaret(AmountSlot.From, (viewModel.state.value as EntryUiState.Ready).from.value, 1)
        val expected = listOf(OperationDetails.Expense(card, 12_500, null, null))

        // Do
        viewModel.openKeypad()
        listOf(5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the other amount focused and back EXPECT typing at the end`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val usd = accounts.create(usdInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setKind(EntryKind.Transfer)
        viewModel.selectAccount(usd)
        viewModel.selectToAccount(card)
        listOf(1, 2).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        viewModel.placeCaret(AmountSlot.From, (viewModel.state.value as EntryUiState.Ready).from.value, 1)
        val expected = listOf(OperationDetails.Transfer(usd, 12_500, card, 700, null))

        // Do
        viewModel.focus(AmountSlot.To)
        listOf(7).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.focus(AmountSlot.From)
        listOf(5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tapped inside the second amount of a transfer EXPECT digit inserted into it`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val usd = accounts.create(usdInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setKind(EntryKind.Transfer)
        viewModel.selectAccount(usd)
        viewModel.selectToAccount(card)
        listOf(5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.focus(AmountSlot.To)
        listOf(1, 2).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.focus(AmountSlot.From)
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Transfer(usd, 500, card, 19_200, null))

        // Do
        viewModel.placeCaret(AmountSlot.To, requireNotNull((viewModel.state.value as EntryUiState.Ready).to).value, 1)
        listOf(9).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN caret moved in a saved foreign purchase EXPECT its rate not asked again`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 389_000, null, null, Money(1_000, USD), ConversionSource.BANK_NONCASH), null, emptySet()))
        val prefill = RecordingPrefill()
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = emptyList<PrefillCall>()

        // Do
        viewModel.placeCaret(AmountSlot.From, (viewModel.state.value as EntryUiState.Ready).from.value, 1)
        advanceUntilIdle()
        val actual = prefill.calls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sign left before a number is erased from the end EXPECT the next amount typed from scratch`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        listOf(5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.onKey(KeypadKey.Minus)
        listOf(3).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        viewModel.placeCaret(AmountSlot.From, (viewModel.state.value as EntryUiState.Ready).from.value, 1)
        viewModel.onKey(KeypadKey.Backspace)
        viewModel.openKeypad()
        val expected = listOf(OperationDetails.Expense(card, 10_000, null, null))

        // Do
        viewModel.onKey(KeypadKey.Backspace)
        listOf(1, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backspace pressed at the left edge of a saved foreign purchase EXPECT its rate not asked again`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 389_000, null, null, Money(1_000, USD), ConversionSource.BANK_NONCASH), null, emptySet()))
        val prefill = RecordingPrefill()
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.placeCaret(AmountSlot.From, (viewModel.state.value as EntryUiState.Ready).from.value, 0)
        val expected = emptyList<PrefillCall>()

        // Do
        viewModel.onKey(KeypadKey.Backspace)
        advanceUntilIdle()
        val actual = prefill.calls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN key without effect pressed in the account amount EXPECT the source of the rate kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val prefill = RecordingPrefill()
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCurrency(USD)
        listOf(1, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        advanceUntilIdle()
        viewModel.focus(AmountSlot.To)
        viewModel.placeCaret(AmountSlot.To, requireNotNull((viewModel.state.value as EntryUiState.Ready).foreign).account.value, 0)
        val expected = ConversionSource.BANK_NONCASH

        // Do
        viewModel.onKey(KeypadKey.Backspace)
        viewModel.save()
        advanceUntilIdle()
        val actual = (operations.observeOperations().first().single().details as OperationDetails.Expense).conversionSource

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN empty account amount cleared before the rate arrived EXPECT the rate still filling it`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val prefill = RecordingPrefill()
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCurrency(USD)
        listOf(1, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.focus(AmountSlot.To)
        val expected = 389_000L

        // Do
        viewModel.clearAmount()
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = (operations.observeOperations().first().single().details as OperationDetails.Expense).amountMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new entry is opened EXPECT nothing to lose`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        viewModel.focus(AmountSlot.From)
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount is typed EXPECT it would be lost`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = true

        // Do
        viewModel.onKey(KeypadKey.Digit(5))
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the typed amount is erased EXPECT nothing to lose`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        viewModel.onKey(KeypadKey.Digit(5))
        viewModel.clearAmount()
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed entry is discarded EXPECT nothing to lose`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        viewModel.onKey(KeypadKey.Digit(5))
        viewModel.setComment("note")
        viewModel.discard()
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN shortcut opens a transfer EXPECT its defaults are nothing to lose`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        accounts.create(cashInput)
        val viewModel = EntryViewModel(
            EntryTarget.NewOfKind(EntryKind.Transfer, card), operations, recurring, accounts, categories, payees, tags, rateConverter,
            fixedClock, deletion, noPrefill, noBankRefresher,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        viewModel.openKeypad()
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the kind is switched to transfer and back EXPECT nothing to lose`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        viewModel.setKind(EntryKind.Transfer)
        viewModel.setKind(EntryKind.Expense)
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is opened for edit EXPECT nothing to lose`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 100_000, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        viewModel.openKeypad()
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the comment of an edited operation changes EXPECT it would be lost`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 100_000, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = true

        // Do
        viewModel.setComment("note")
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the rate fills the account amount EXPECT the typed amount alone counts`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = EntryViewModel(
            EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion,
            RecordingPrefill(), noBankRefresher,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        viewModel.selectCurrency(USD)
        viewModel.onKey(KeypadKey.Digit(5))
        advanceUntilIdle()
        viewModel.clearAmount()
        viewModel.selectCurrency(AMD)
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the cursor is moved inside the amount EXPECT nothing to lose`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 2_300, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        viewModel.placeCaret(AmountSlot.From, (viewModel.state.value as EntryUiState.Ready).from.value, 1)
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a digit is typed in the middle of the amount EXPECT it would be lost`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 2_300, null, null), null, emptySet()))
        val viewModel = EntryViewModel(EntryTarget.Edit(id), operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = "253" to true

        // Do
        viewModel.placeCaret(AmountSlot.From, (viewModel.state.value as EntryUiState.Ready).from.value, 1)
        viewModel.onKey(KeypadKey.Digit(5))
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).from.value to viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new entry starts on the default account EXPECT nothing to lose`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher, defaultAccount = FixedDefaultAccount(cash))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        viewModel.openKeypad()
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a save is under way EXPECT the screen told`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = EntryViewModel(EntryTarget.New, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = true

        // Do
        viewModel.onKey(KeypadKey.Digit(5))
        viewModel.save()
        advanceUntilIdle()
        val actual = viewModel.saving.value

        // Check
        assertEquals(expected, actual)
    }

    private fun failingViewModel(): EntryViewModel {
        val broken = object : OperationRepository by operations {
            override suspend fun create(input: OperationInput, externalRef: ExternalRef?, originalPayee: String?, recurringOperationId: RecurringOperationId?) = error("broken storage")
        }
        return EntryViewModel(EntryTarget.New, broken, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
    }

    @Test
    fun `WHEN the write fails not with a domain error EXPECT the editor free and a message`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = failingViewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.onKey(KeypadKey.Digit(5))
        val expected = false to "Не удалось сохранить операцию"

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = viewModel.saving.value to viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }
}

private class FixedDefaultAccount(private val id: AccountId) : DefaultAccountPreference {
    override fun observe(): Flow<AccountId?> = flowOf(id)

    override suspend fun set(id: AccountId) = error("unexpected")
}
