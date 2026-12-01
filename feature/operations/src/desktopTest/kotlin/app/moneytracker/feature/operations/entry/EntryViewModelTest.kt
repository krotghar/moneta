package app.moneytracker.feature.operations.entry

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.designsystem.component.KeypadKey
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.core.rates.Conversion
import app.moneytracker.core.rates.RateConverter
import app.moneytracker.core.rates.RateTable
import app.moneytracker.feature.operations.deletion.RepositoryOperationDeletion
import app.moneytracker.feature.operations.entry.logic.AmountSlot
import app.moneytracker.feature.operations.entry.logic.CategoryMode
import app.moneytracker.feature.operations.entry.logic.EntryKind
import app.moneytracker.feature.operations.picker.PayeePick
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant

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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(null, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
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
        val viewModel = EntryViewModel(id, operations, accounts, categories, payees, tags, rateConverter, fixedClock, deletion)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.focus(AmountSlot.To)
        advanceUntilIdle()
        val actual = (viewModel.state.value as EntryUiState.Ready).keypadVisible

        // Check
        assertEquals(true, actual)
    }
}
