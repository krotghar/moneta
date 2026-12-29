package app.moneta.feature.operations.entry

import app.moneta.feature.operations.entry.logic.EntryKind
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.navigation.RecurringFormRoute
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
import app.moneta.feature.operations.entry.debt.DebtEntryTarget
import app.moneta.feature.operations.entry.debt.DebtEntryViewModel
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.EntryError
import app.moneta.feature.operations.entry.logic.RATE_SEARCH_MESSAGE
import app.moneta.feature.operations.recurring.RecurringFormViewModel
import app.moneta.feature.operations.recurring.RuleEdits
import app.moneta.feature.operations.table.OperationEdits
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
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
private val EUR = CurrencyCode("EUR")
private val cashInput = cardInput.copy(name = "Cash", type = AccountType.CASH)
private val depositInput = cardInput.copy(name = "Deposit", type = AccountType.DEPOSIT, inBudget = false)
private val monthly = RecurrenceRule(LocalDate(2026, 11, 28), null, PeriodUnit.MONTH, 1)

/** 390 ֏ for a dollar, 420 ֏ for a euro. */
private val dramsFor = mapOf(AMD to 1L, USD to 390L, EUR to 420L)

private fun converted(amount: Money, target: CurrencyCode): Money {
    val drams = amount.amountMinor * dramsFor.getValue(amount.currency)
    val rate = dramsFor.getValue(target)
    return Money((drams + rate / 2) / rate, target)
}

private val rateConverter = object : RateConverter {
    override suspend fun convert(amount: Money, target: CurrencyCode, date: LocalDate): Conversion =
        Conversion.Converted(converted(amount, target), emptyList())

    override suspend fun table(currencies: Set<CurrencyCode>, until: LocalDate): RateTable =
        throw UnsupportedOperationException("not used by the forms")
}

/** An account of another currency: the money stays the same, not the number. */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountCurrencyChangeTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@AccountCurrencyChangeTest.dispatcher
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

    private var rateGate = CompletableDeferred(Unit)
    private var rateKnown = true
    private var onAnswer = {}

    private val prefill = object : AmountPrefill {
        override suspend fun prefill(accountId: AccountId, original: Money, date: LocalDate, direction: PrefillDirection): PrefillResult {
            rateGate.await()
            if (!rateKnown) return PrefillResult.MissingRate(original.currency, date)
            val target = accounts.observeAccounts().first().first { it.id == accountId }.currency
            onAnswer()
            return PrefillResult.Ready(Prefill(converted(original, target), ConversionSource.CBA, null, null, date, false))
        }
    }

    private fun TestScope.form(target: EntryTarget, operations: OperationRepository = this@AccountCurrencyChangeTest.operations): EntryViewModel {
        val viewModel = EntryViewModel(target, operations, recurring, accounts, categories, payees, tags, rateConverter, fixedClock, deletion, prefill, noBankRefresher)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        return viewModel
    }

    private suspend fun dollars(type: AccountType = AccountType.CARD) = accounts.create(cardInput.copy(name = "Dollars", type = type, currency = USD))

    private suspend fun euros() = accounts.create(cardInput.copy(name = "Euros", currency = EUR))

    private suspend fun add(details: OperationDetails): OperationId = operations.create(OperationInput(today, details, null, emptySet()))

    private suspend fun moneyOf(id: OperationId): List<Long> = amounts(operations.observeOperation(id).first()!!.details)

    private fun amounts(details: OperationDetails): List<Long> = when (details) {
        is OperationDetails.Expense -> listOf(details.amountMinor)
        is OperationDetails.Income -> listOf(details.amountMinor)
        is OperationDetails.Debt -> listOf(details.amountMinor)
        is OperationDetails.Transfer -> listOf(details.fromAmountMinor, details.toAmountMinor)
    }

    private fun TestScope.save(viewModel: EntryViewModel) {
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
    }

    @Test
    fun `WHEN a dram expense moves to a dollar card EXPECT dollars by the rate`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(1_641L)

        // Do
        viewModel.selectAccount(dollars)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dram expense moves to dollars in cash EXPECT dollars by the rate`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars(AccountType.CASH)
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(1_641L)

        // Do
        viewModel.selectAccount(dollars)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dollar expense moves to a dram card EXPECT drams by the rate`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = add(OperationDetails.Expense(dollars, 1_641, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(639_990L)

        // Do
        viewModel.selectAccount(card)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dollar expense moves to a euro card EXPECT euros by the rate`() = runTest(dispatcher) {
        // Prepare
        val dollars = dollars()
        val euros = euros()
        val id = add(OperationDetails.Expense(dollars, 1_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(929L)

        // Do
        viewModel.selectAccount(euros)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dram income moves to a dollar card EXPECT dollars by the rate`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = add(OperationDetails.Income(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(1_641L)

        // Do
        viewModel.selectAccount(dollars)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dram expense goes to a dollar card and back before saving EXPECT the amount as it was`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(640_000L)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.selectAccount(card)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the paying side of a dram transfer becomes a dollar card EXPECT dollars paid and drams credited`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val dollars = dollars()
        val id = add(OperationDetails.Transfer(card, 640_000, cash, 640_000, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(1_641L, 640_000L)

        // Do
        viewModel.selectAccount(dollars)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the receiving side of a dram transfer becomes a dollar card EXPECT drams paid and dollars credited`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val dollars = dollars()
        val id = add(OperationDetails.Transfer(card, 640_000, cash, 640_000, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(640_000L, 1_641L)

        // Do
        viewModel.selectToAccount(dollars)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the paying side of a dollar and dram transfer becomes a euro card EXPECT euros paid and the credited drams kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val euros = euros()
        val id = add(OperationDetails.Transfer(dollars, 1_000, card, 390_000, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(929L, 390_000L)

        // Do
        viewModel.selectAccount(euros)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dollar purchase on a dram card moves to cash in euros EXPECT euros by the rate`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val euros = accounts.create(cashInput.copy(name = "Euros", currency = EUR))
        val id = add(OperationDetails.Expense(card, 390_000, null, null, Money(1_000, USD), ConversionSource.CBA))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(929L)

        // Do
        viewModel.selectAccount(euros)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dram payment is posted from a dollar card EXPECT dollars by the rate`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 640_000, null, null), null, monthly))
        val viewModel = form(EntryTarget.Post(rule, LocalDate(2026, 11, 28)))
        val expected = listOf(1_641L)

        // Do
        viewModel.selectAccount(dollars)
        save(viewModel)
        val actual = operations.observeOperations().first().flatMap { amounts(it.details) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new expense is typed and then a dollar card chosen EXPECT the typed number in dollars`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val dollars = dollars()
        val viewModel = form(EntryTarget.New)
        listOf(6, 4, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        val expected = listOf(640_000L)

        // Do
        viewModel.selectAccount(dollars)
        save(viewModel)
        val actual = operations.observeOperations().first().flatMap { amounts(it.details) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the card of the wide window moves an expense to dollars and it is undone EXPECT dollars and then the drams back`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val edits = OperationEdits(operations, accounts, categories, payees, goals, recurring, application.koin.get(), tags, undo, scope)
        val viewModel = form(EntryTarget.Edit(id), edits.forms.operations)
        val expected = listOf(1_641L) to listOf(640_000L)

        // Do
        viewModel.selectAccount(dollars)
        save(viewModel)
        val written = moneyOf(id)
        undo.undoLast()
        advanceUntilIdle()
        val actual = written to moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dram debt moves to a dollar card EXPECT dollars by the rate`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = add(OperationDetails.Debt(card, 640_000, DebtDirection.GIVEN, payees.create("Арам")))
        val viewModel = DebtEntryViewModel(DebtEntryTarget.Edit(id), operations, recurring, accounts, categories, payees, { flowOf(today) }, deletion, prefill)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(1_641L)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dram rule moves to a dollar card EXPECT dollars by the rate`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 640_000, null, null), null, monthly))
        val viewModel = RecurringFormViewModel(RecurringFormRoute(recurringId = id.value.toString()), recurring, accounts, categories, payees, operations, application.koin.get(), RuleEdits(recurring, undo), prefill)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(1_641L)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = amounts(recurring.observeRecurringOperation(id).first()!!.details)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the card of the wide window moves a dram rule to dollars EXPECT dollars by the rate`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 640_000, null, null), null, monthly))
        val viewModel = RecurringFormViewModel(RecurringFormRoute(recurringId = id.value.toString()), recurring, accounts, categories, payees, operations, application.koin.get(), RuleEdits(recurring, undo), prefill)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(1_641L)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.submit {}
        advanceUntilIdle()
        val actual = amounts(recurring.observeRecurringOperation(id).first()!!.details)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the receiving side of a transfer rule becomes a dollar card EXPECT drams paid and dollars credited`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val deposit = accounts.create(depositInput)
        val dollars = dollars()
        val id = recurring.create(RecurringOperationInput(OperationDetails.Transfer(card, 640_000, deposit, 640_000, null), null, monthly))
        val viewModel = RecurringFormViewModel(RecurringFormRoute(recurringId = id.value.toString()), recurring, accounts, categories, payees, operations, application.koin.get(), RuleEdits(recurring, undo), prefill)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(640_000L, 1_641L)

        // Do
        viewModel.selectToAccount(dollars)
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = amounts(recurring.observeRecurringOperation(id).first()!!.details)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dollar purchase with a typed dram amount goes to euros and back EXPECT the typed drams`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val euros = euros()
        val id = add(OperationDetails.Expense(card, 401_300, null, null, Money(1_000, USD), ConversionSource.MANUAL))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(401_300L)

        // Do
        viewModel.selectAccount(euros)
        advanceUntilIdle()
        viewModel.selectAccount(card)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dram expense passes through dollars to euros EXPECT euros counted from the drams`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val euros = euros()
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(1_524L)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.selectAccount(euros)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another amount is typed on the dollar card and the dram one comes back EXPECT the typed amount in drams`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(500L)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.clearAmount()
        viewModel.onKey(KeypadKey.Digit(5))
        advanceUntilIdle()
        viewModel.selectAccount(card)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer goes to a dollar card and back EXPECT its amounts as they were`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val euros = euros()
        val id = add(OperationDetails.Transfer(card, 640_000, euros, 1_600, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(640_000L, 1_600L)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.selectAccount(card)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the credited amount is typed after the change and the dram card comes back EXPECT drams counted from the typed amount`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val euros = euros()
        val id = add(OperationDetails.Transfer(card, 640_000, euros, 1_600, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(210_000L, 500L)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.focus(AmountSlot.To)
        viewModel.clearAmount()
        viewModel.onKey(KeypadKey.Digit(5))
        viewModel.selectAccount(card)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the paying side of a transfer becomes its receiving account EXPECT the credited amount paid`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = add(OperationDetails.Transfer(card, 640_000, dollars, 1_600, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(1_600L, 624_000L)

        // Do
        viewModel.selectAccount(dollars)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer is saved while the rate is looked up EXPECT nothing written`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val dollars = dollars()
        val id = add(OperationDetails.Transfer(card, 640_000, cash, 640_000, null))
        val viewModel = form(EntryTarget.Edit(id))
        rateGate = CompletableDeferred()
        val expected = RATE_SEARCH_MESSAGE to listOf(640_000L, 640_000L)

        // Do
        viewModel.selectToAccount(dollars)
        save(viewModel)
        val actual = viewModel.messages.first() to moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no rate for the new side of a transfer EXPECT the amount asked for`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val dollars = dollars()
        val id = add(OperationDetails.Transfer(card, 640_000, cash, 640_000, null))
        val viewModel = form(EntryTarget.Edit(id))
        rateKnown = false
        val expected = EntryError.NoToAmount.text to listOf(640_000L, 640_000L)

        // Do
        viewModel.selectToAccount(dollars)
        save(viewModel)
        val actual = viewModel.messages.first() to moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a debt is saved while the rate is looked up EXPECT nothing written`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = add(OperationDetails.Debt(card, 640_000, DebtDirection.GIVEN, payees.create("Арам")))
        val viewModel = DebtEntryViewModel(DebtEntryTarget.Edit(id), operations, recurring, accounts, categories, payees, { flowOf(today) }, deletion, prefill)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        rateGate = CompletableDeferred()
        val expected = RATE_SEARCH_MESSAGE to listOf(640_000L)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = viewModel.messages.first() to moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a debt goes to a dollar card and back EXPECT nothing to lose`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = add(OperationDetails.Debt(card, 640_000, DebtDirection.GIVEN, payees.create("Арам")))
        val viewModel = DebtEntryViewModel(DebtEntryTarget.Edit(id), operations, recurring, accounts, categories, payees, { flowOf(today) }, deletion, prefill)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.selectAccount(card)
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a rule is saved while the rate is looked up EXPECT nothing written`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 640_000, null, null), null, monthly))
        val viewModel = RecurringFormViewModel(RecurringFormRoute(recurringId = id.value.toString()), recurring, accounts, categories, payees, operations, application.koin.get(), RuleEdits(recurring, undo), prefill)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        rateGate = CompletableDeferred()
        val expected = RATE_SEARCH_MESSAGE to listOf(640_000L)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = viewModel.messages.first() to amounts(recurring.observeRecurringOperation(id).first()!!.details)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount typed into the card of a rule moves to dollars EXPECT dollars counted from the typed amount`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 640_000, null, null), null, monthly))
        val viewModel = RecurringFormViewModel(RecurringFormRoute(recurringId = id.value.toString()), recurring, accounts, categories, payees, operations, application.koin.get(), RuleEdits(recurring, undo), prefill)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(1_000L)

        // Do
        viewModel.setAmountText(AmountSlot.From, "3900")
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.submit {}
        advanceUntilIdle()
        val actual = amounts(recurring.observeRecurringOperation(id).first()!!.details)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new rule is typed and then a dollar card chosen EXPECT the typed number in dollars`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val dollars = dollars()
        val viewModel = RecurringFormViewModel(RecurringFormRoute(), recurring, accounts, categories, payees, operations, application.koin.get(), RuleEdits(recurring, undo), prefill)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(2_500L)

        // Do
        listOf(2, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = recurring.observeRecurringOperations().first().flatMap { amounts(it.details) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dram expense on a dollar card becomes a transfer EXPECT its dollars paid`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val deposit = accounts.create(depositInput.copy(currency = USD))
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(1_641L, 1_641L)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.setKind(EntryKind.Transfer)
        viewModel.selectToAccount(deposit)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the currency of the purchase is taken off in dollars cash EXPECT the dollars counted by the rate`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars(AccountType.CASH)
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(1_641L)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.selectCurrency(USD)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dollars are chosen for a ready dram expense and drams again EXPECT the amount as it was`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(640_000L)

        // Do
        viewModel.selectCurrency(USD)
        advanceUntilIdle()
        viewModel.selectCurrency(AMD)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the day changes between dollars chosen and drams again EXPECT the amount as it was`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(640_000L)

        // Do
        viewModel.selectCurrency(USD)
        advanceUntilIdle()
        viewModel.setDate(LocalDate(2026, 11, 29))
        advanceUntilIdle()
        viewModel.selectCurrency(AMD)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dollars are chosen, the account goes to dollars and back and drams are chosen EXPECT the amount as it was`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = dollars()
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(640_000L)

        // Do
        viewModel.selectCurrency(USD)
        advanceUntilIdle()
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.selectAccount(card)
        advanceUntilIdle()
        viewModel.selectCurrency(AMD)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dollars are chosen and typed over and drams chosen again EXPECT drams of the typed dollars`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(195_000L)

        // Do
        viewModel.selectCurrency(USD)
        viewModel.clearAmount()
        viewModel.onKey(KeypadKey.Digit(5))
        advanceUntilIdle()
        viewModel.selectCurrency(AMD)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a digit is typed and erased between dollars chosen and drams again EXPECT the amount as it was`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(640_000L)

        // Do
        viewModel.selectCurrency(USD)
        viewModel.onKey(KeypadKey.Digit(5))
        advanceUntilIdle()
        viewModel.onKey(KeypadKey.Backspace)
        advanceUntilIdle()
        viewModel.selectCurrency(AMD)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount of the account is typed after dollars are chosen and drams chosen again EXPECT that amount`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(700L)

        // Do
        viewModel.selectCurrency(USD)
        advanceUntilIdle()
        viewModel.focus(AmountSlot.To)
        viewModel.clearAmount()
        viewModel.onKey(KeypadKey.Digit(7))
        viewModel.selectCurrency(AMD)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN euros and then dollars are chosen and drams again EXPECT the amount as it was`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(640_000L)

        // Do
        listOf(EUR, USD, AMD).forEach {
            viewModel.selectCurrency(it)
            advanceUntilIdle()
        }
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the purchase left with the card and dollars are chosen again EXPECT the amount paid last`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val id = add(OperationDetails.Expense(card, 390_000, null, null, Money(1_000, USD), ConversionSource.MANUAL))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(420_000L)

        // Do
        viewModel.selectCurrency(EUR)
        advanceUntilIdle()
        viewModel.selectAccount(cash)
        viewModel.selectAccount(card)
        viewModel.selectCurrency(USD)
        advanceUntilIdle()
        viewModel.selectCurrency(AMD)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount is typed just as the rate for it comes EXPECT the typed one`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val dollars = dollars()
        val id = add(OperationDetails.Transfer(card, 640_000, cash, 640_000, null))
        val viewModel = form(EntryTarget.Edit(id))
        onAnswer = {
            viewModel.focus(AmountSlot.From)
            viewModel.clearAmount()
            viewModel.onKey(KeypadKey.Digit(5))
        }
        val expected = listOf(500L, 640_000L)

        // Do
        viewModel.selectAccount(dollars)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dollars are chosen, the account goes to euros and euros are chosen EXPECT euros by the rate`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val euros = euros()
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(594_286L)

        // Do
        viewModel.selectCurrency(USD)
        advanceUntilIdle()
        viewModel.selectAccount(euros)
        advanceUntilIdle()
        viewModel.selectCurrency(EUR)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another dollar account is chosen before the rate comes EXPECT dollars by the rate`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val first = dollars()
        val second = accounts.create(cashInput.copy(name = "Dollars 2", currency = USD))
        val id = add(OperationDetails.Expense(card, 640_000, null, null))
        val viewModel = form(EntryTarget.Edit(id))
        val expected = listOf(1_641L)

        // Do
        viewModel.selectAccount(first)
        viewModel.selectAccount(second)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rate comes after an amount was typed EXPECT the typed one`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cashInput)
        val dollars = dollars()
        val id = add(OperationDetails.Transfer(card, 640_000, cash, 640_000, null))
        val viewModel = form(EntryTarget.Edit(id))
        rateGate = CompletableDeferred()
        val expected = listOf(640_000L, 1_500L)

        // Do
        viewModel.selectToAccount(dollars)
        advanceUntilIdle()
        viewModel.focus(AmountSlot.To)
        listOf(1, 5).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        rateGate.complete(Unit)
        save(viewModel)
        val actual = moneyOf(id)

        // Check
        assertEquals(expected, actual)
    }
}
