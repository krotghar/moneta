package app.moneytracker.feature.operations.entry

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.designsystem.component.KeypadKey
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.account.PaymentSystem
import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.ConversionSource
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRateType
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.core.rates.AmountPrefill
import app.moneytracker.core.rates.BankRatesRefresher
import app.moneytracker.core.rates.BankRefreshResult
import app.moneytracker.core.rates.Conversion
import app.moneytracker.core.rates.Prefill
import app.moneytracker.core.rates.PrefillDirection
import app.moneytracker.core.rates.PrefillResult
import app.moneytracker.core.rates.RateConverter
import app.moneytracker.core.rates.RateTable
import app.moneytracker.feature.operations.deletion.RepositoryOperationDeletion
import app.moneytracker.feature.operations.entry.logic.AmountSlot
import app.moneytracker.feature.operations.entry.logic.CategoryMode
import app.moneytracker.feature.operations.entry.logic.EntryKind
import app.moneytracker.feature.operations.picker.PayeePick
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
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
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val taxiInput = CategoryInput(null, "Taxi", CategoryKind.EXPENSE, false, null, null)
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
            MoneyTrackerDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val accounts = application.koin.get<AccountRepository>()
    private val categories = application.koin.get<CategoryRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val payees = application.koin.get<PayeeRepository>()
    private val tags = application.koin.get<TagRepository>()
    private val deletion = RepositoryOperationDeletion(operations, CoroutineScope(SupervisorJob() + dispatcher))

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
    fun `WHEN new entry opened EXPECT first budget account and first category by name selected`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        accounts.create(cashInput)
        val food = categories.create(foodInput)
        categories.create(taxiInput)
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = card to food.value.toString()

        // Do
        advanceUntilIdle()
        val ready = viewModel.state.value as EntryUiState.Ready
        val actual = ready.fromAccounts.single { it.selected }.id to ready.selectedCategoryKey

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount typed and saved EXPECT expense created with default account and category`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(foodInput)
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationInput(today, OperationDetails.Expense(card, 1_840_000, food, null), null, emptySet()))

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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
    fun `WHEN payee with category picked EXPECT its category selected`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        categories.create(foodInput)
        val taxi = categories.create(taxiInput)
        val shop = payees.create("Shop")
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = taxi.value.toString()

        // Do
        viewModel.applyPayee(PayeePick(shop, "Shop", taxi))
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        categories.delete(food)
        advanceUntilIdle()
        val expected = "Счёт, категория или метка были удалены — выберите заново"

        // Do
        viewModel.onKey(KeypadKey.Digit(5))
        viewModel.save()
        advanceUntilIdle()
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved twice in a row EXPECT one operation and one closed event`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).keypadVisible

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN existing operation opened EXPECT keypad hidden`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(OperationInput(today, OperationDetails.Expense(card, 1_000, null, null), null, emptySet()))
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val food = categories.create(foodInput)
        val prefill = RecordingPrefill()
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(card, 972_500, food, null, Money(2_500, USD), ConversionSource.BANK_NONCASH))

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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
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
        val food = categories.create(foodInput)
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(card, 970_000, food, null, Money(25_000, USD), ConversionSource.MANUAL))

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
        val food = categories.create(foodInput)
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(card, 972_500, food, null, Money(2_500, USD), ConversionSource.BANK_NONCASH))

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
        val food = categories.create(foodInput)
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(cash, 972_500, food, null))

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
        val food = categories.create(foodInput)
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(usdCard, 2_500, food, null))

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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, refresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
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
        val food = categories.create(foodInput)
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill { original -> PrefillResult.Ready(Prefill(Money(original.amountMinor * 2, USD), ConversionSource.CBA, null, null, today, false)) }, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(cash, 2_500, food, null))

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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, failing, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, failing, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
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
        val food = categories.create(foodInput)
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(OperationDetails.Expense(card, 972_500, food, null, Money(2_500, USD), ConversionSource.BANK_NONCASH))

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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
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
        viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, RecordingPrefill(), noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.applyPayee(PayeePick(shop, "Shop", null))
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, noPrefill, noBankRefresher)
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
}
