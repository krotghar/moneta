package app.moneta.feature.operations.entry.debt

import app.moneta.core.rates.PrefillResult
import app.moneta.core.rates.PrefillDirection
import app.moneta.core.rates.AmountPrefill
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.money.Money
import app.moneta.core.model.account.AccountId
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.AmountFieldKind
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.debt.DebtLedger
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.operations.deletion.RepositoryOperationDeletion
import app.moneta.feature.operations.entry.logic.SaveWay
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import java.util.Properties
import app.moneta.core.model.common.DefaultAccountPreference
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val today = LocalDate(2026, 11, 30)
private val planDate = LocalDate(2026, 11, 28)
private val cardInput = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, today, null)
private val dollarInput = cardInput.copy(name = "Dollars", currency = USD)
private val monthly = RecurrenceRule(LocalDate(2026, 10, 28), null, PeriodUnit.MONTH, 1)
private val futureDate = LocalDate(2026, 12, 5)
private val laterDate = LocalDate(2026, 12, 12)
private val noPrefill = object : AmountPrefill {
    override suspend fun prefill(accountId: AccountId, original: Money, date: LocalDate, direction: PrefillDirection): PrefillResult =
        PrefillResult.MissingRate(original.currency, date)
}

@OptIn(ExperimentalCoroutinesApi::class)
class DebtEntryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@DebtEntryViewModelTest.dispatcher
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
    private val deletion = RepositoryOperationDeletion(operations, recurring, CoroutineScope(SupervisorJob() + dispatcher))

    private val defaultAccount = application.koin.get<DefaultAccountPreference>()

    private fun viewModel(target: DebtEntryTarget) =
        DebtEntryViewModel(target, operations, recurring, accounts, categories, payees, { flowOf(today) }, deletion, noPrefill, defaultAccount)

    private fun DebtEntryViewModel.type(vararg digits: Int) = digits.forEach { onKey(KeypadKey.Digit(it)) }

    private suspend fun debts() = operations.observeOperations().first().map { it.details as OperationDetails.Debt }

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
    fun `WHEN comment typed with spaces around EXPECT it saved without them`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val person = payees.create("Арам")
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.GIVE))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = "за обед " to "за обед"

        // Do
        viewModel.type(1, 0)
        viewModel.setComment("за обед ")
        advanceUntilIdle()
        val shown = (viewModel.state.value as DebtEntryUiState.Ready).comment
        viewModel.save()
        advanceUntilIdle()
        val actual = shown to operations.observeOperations().first().single().comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the comment of a debt is edited EXPECT the amount the side and the envelope kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val food = categories.create(CategoryInput(null, "Еда", CategoryKind.EXPENSE, false, null, null))
        val details = OperationDetails.Debt(card, 5_000, DebtDirection.GIVEN, person, food)
        val id = operations.create(OperationInput(today, details, "обед", emptySet()))
        val viewModel = viewModel(DebtEntryTarget.Edit(id))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Triple(true, details, "ужин")

        // Do
        viewModel.setComment("ужин")
        advanceUntilIdle()
        val edited = viewModel.edited.value
        viewModel.save()
        advanceUntilIdle()
        val written = operations.observeOperations().first().single()
        val actual = Triple(edited, written.details, written.comment)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the comment of a debt is emptied EXPECT none written`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val id = operations.create(OperationInput(today, OperationDetails.Debt(card, 5_000, DebtDirection.GIVEN, person), "обед", emptySet()))
        val viewModel = viewModel(DebtEntryTarget.Edit(id))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected: String? = null

        // Do
        viewModel.setComment("")
        viewModel.save()
        advanceUntilIdle()
        val actual = operations.observeOperations().first().single().comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the user owes and return is saved EXPECT a given debt`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(card, 5_000, DebtDirection.RECEIVED, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(card, 2_000, DebtDirection.GIVEN, person)

        // Do
        viewModel.type(2, 0)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single { it.amountMinor == 2_000L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN default account chosen and last operation on another EXPECT new debt saved on the default account`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val cash = accounts.create(cardInput.copy(name = "Cash"))
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(card, 5_000, DebtDirection.GIVEN, person), null, emptySet()))
        defaultAccount.set(cash)
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.GIVE))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(cash, 2_000, DebtDirection.GIVEN, person)

        // Do
        viewModel.type(2, 0)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single { it.amountMinor == 2_000L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN most expenses were on another account EXPECT new debt starts from it`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val wallet = accounts.create(cardInput.copy(name = "Wallet"))
        operations.create(OperationInput(today, OperationDetails.Expense(wallet, 5_000, null, null), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New())
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = wallet

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as DebtEntryUiState.Ready).accounts.single { it.selected }.id

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing debt opened EXPECT the moment it was recorded`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val input = OperationInput(today, OperationDetails.Debt(card, 5_000, DebtDirection.GIVEN, person), null, emptySet())
        val id = operations.createAll(listOf(NewOperation(input, null, null, null, createdAt = Instant.parse("2025-11-29T21:05:00Z")))).single()
        val viewModel = viewModel(DebtEntryTarget.Edit(id))
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = "Записано 30 ноября 2025, 01:05"

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as DebtEntryUiState.Ready).recorded

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited debt changed elsewhere and the edit shown again EXPECT the form loaded anew`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val id = operations.create(OperationInput(today, OperationDetails.Debt(card, 5_000, DebtDirection.GIVEN, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.Edit(id))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        operations.update(id, OperationInput(today, OperationDetails.Debt(card, 7_000, DebtDirection.GIVEN, person), null, emptySet()))
        advanceUntilIdle()
        val expected = "70"

        // Do
        viewModel.refreshIfChanged()
        advanceUntilIdle()
        val actual = (viewModel.state.value as DebtEntryUiState.Ready).amount.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited debt deleted elsewhere and the edit shown again EXPECT the screen closed`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val id = operations.create(OperationInput(today, OperationDetails.Debt(card, 5_000, DebtDirection.GIVEN, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.Edit(id))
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
    fun `WHEN the only debt is edited and switched to return EXPECT its own amount not counted in the saldo`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val id = operations.create(OperationInput(today, OperationDetails.Debt(card, 5_000, DebtDirection.RECEIVED, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.Edit(id))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = DebtDirection.RECEIVED

        // Do
        viewModel.setSegment(DebtEntryKind.RETURN.ordinal)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single().direction

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new person has the name of an existing one EXPECT the existing person selected and no payee added`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val viewModel = viewModel(DebtEntryTarget.New())
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(card, 1_000, DebtDirection.GIVEN, person) to 1

        // Do
        viewModel.addPerson(" арам ")
        advanceUntilIdle()
        viewModel.type(1, 0)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single() to payees.observePayees().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new person has an unknown name EXPECT the person created and used`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = viewModel(DebtEntryTarget.New())
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf("Карен")

        // Do
        viewModel.addPerson("Карен")
        advanceUntilIdle()
        viewModel.type(1, 0)
        viewModel.save()
        advanceUntilIdle()
        val names = payees.observePayees().first().associate { it.id to it.name }
        val actual = debts().map { names[it.counterpartyId] }

        // Check
        assertEquals(expected, actual)
    }

    private suspend fun postTarget(amountMinor: Long): Pair<DebtEntryTarget.Post, app.moneta.core.model.payee.PayeeId> {
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Debt(card, amountMinor, DebtDirection.GIVEN, person), null, monthly))
        return DebtEntryTarget.Post(rule, planDate) to person
    }

    private suspend fun ruleAmount(target: DebtEntryTarget.Post) =
        (recurring.observeRecurringOperation(target.recurringId).first()?.details as OperationDetails.Debt).amountMinor

    @Test
    fun `WHEN different amount posted with the switch on EXPECT operation and rule both take it`() = runTest(dispatcher) {
        // Prepare
        val (target, _) = postTarget(1_000_000)
        val viewModel = viewModel(target)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = 500_000L to 500_000L

        // Do
        viewModel.clearAmount()
        viewModel.type(5, 0, 0, 0)
        viewModel.setRememberAmount(true)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single().amountMinor to ruleAmount(target)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rule was moved to a dollar account while the debt is posted in drams EXPECT its amount kept`() = runTest(dispatcher) {
        // Prepare
        val (target, person) = postTarget(1_000_000)
        val viewModel = viewModel(target)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val dollars = accounts.create(dollarInput)
        recurring.update(target.recurringId, RecurringOperationInput(OperationDetails.Debt(dollars, 3_000, DebtDirection.GIVEN, person), null, monthly))
        advanceUntilIdle()
        val expected = 500_000L to 3_000L

        // Do
        viewModel.clearAmount()
        viewModel.type(5, 0, 0, 0)
        viewModel.setRememberAmount(true)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single().amountMinor to ruleAmount(target)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN person of the rule merged and another one chosen with the switch on EXPECT operation and rule both take the amount`() = runTest(dispatcher) {
        // Prepare
        val (target, _) = postTarget(1_000_000)
        val viewModel = viewModel(target)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val gone = payees.observePayees().first().single().id
        val other = payees.create("Гор")
        payees.merge(gone, other)
        advanceUntilIdle()
        val expected = (500_000L to other) to 500_000L

        // Do
        viewModel.clearAmount()
        viewModel.type(5, 0, 0, 0)
        viewModel.setRememberAmount(true)
        viewModel.selectPerson(other)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single().let { it.amountMinor to it.counterpartyId } to ruleAmount(target)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN different amount posted with the switch off EXPECT the rule keeps its amount`() = runTest(dispatcher) {
        // Prepare
        val (target, _) = postTarget(1_000_000)
        val viewModel = viewModel(target)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = 500_000L to 1_000_000L

        // Do
        viewModel.clearAmount()
        viewModel.type(5, 0, 0, 0)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single().amountMinor to ruleAmount(target)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule amount posted with the switch on EXPECT the rule keeps its amount`() = runTest(dispatcher) {
        // Prepare
        val (target, _) = postTarget(1_000_000)
        val viewModel = viewModel(target)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = 1_000_000L to 1_000_000L

        // Do
        viewModel.setRememberAmount(true)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single().amountMinor to ruleAmount(target)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence was posted meanwhile EXPECT already posted message and one operation`() = runTest(dispatcher) {
        // Prepare
        val (target, person) = postTarget(1_000_000)
        val viewModel = viewModel(target)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val card = accounts.observeAccounts().first().single().id
        recurring.post(target.recurringId, planDate, OperationInput(today, OperationDetails.Debt(card, 1_000_000, DebtDirection.GIVEN, person), null, emptySet()))
        val expected = "Уже проведена" to 1

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = viewModel.messages.first() to operations.observeOperations().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new debt dated after today is saved EXPECT a one-time rule and no operation`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.GIVE))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Pair(
            listOf(OneTimePlan.input(OperationInput(futureDate, OperationDetails.Debt(card, 2_000, DebtDirection.GIVEN, person), null, emptySet()))),
            0,
        )

        // Do
        viewModel.type(2, 0)
        viewModel.setDate(futureDate)
        viewModel.save()
        advanceUntilIdle()
        val actual = Pair(recurring.observeRecurringOperations().first().map { it.toInput() }, debts().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing debt moved after today EXPECT one-time rule with its id and operation deleted`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val id = operations.create(OperationInput(today, OperationDetails.Debt(card, 5_000, DebtDirection.GIVEN, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.Edit(id))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Pair(listOf(id.value to OneTimePlan.rule(futureDate)), 0)

        // Do
        viewModel.setDate(futureDate)
        viewModel.save()
        advanceUntilIdle()
        val actual = Pair(recurring.observeRecurringOperations().first().map { it.id.value to it.rule }, debts().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt posted from a rule moved after today EXPECT refusal and it stays as it was`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val details = OperationDetails.Debt(card, 5_000, DebtDirection.GIVEN, person)
        val rule = recurring.create(RecurringOperationInput(details, null, monthly))
        val id = recurring.post(rule, planDate, OperationInput(planDate, details, null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.Edit(id))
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
    fun `WHEN one-time debt edited to a later date EXPECT the rule moved and nothing posted`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Debt(card, 5_000, DebtDirection.GIVEN, person), null, OneTimePlan.rule(futureDate)))
        val viewModel = viewModel(DebtEntryTarget.Post(rule, futureDate, editPlanned = true))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Pair(OneTimePlan.rule(laterDate), 0)

        // Do
        viewModel.setDate(laterDate)
        viewModel.save()
        advanceUntilIdle()
        val actual = Pair(recurring.observeRecurringOperation(rule).first()?.rule, debts().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN repeating debt rule posted with a date after today EXPECT refusal message and nothing posted`() = runTest(dispatcher) {
        // Prepare
        val (target, _) = postTarget(1_000_000)
        val viewModel = viewModel(target)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = SaveWay.FUTURE_POST_MESSAGE to 0

        // Do
        viewModel.setDate(futureDate)
        viewModel.save()
        advanceUntilIdle()
        val actual = viewModel.messages.first() to debts().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tapped inside the amount and digit typed EXPECT it inserted at the tap`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.GIVE))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.type(1, 2)
        advanceUntilIdle()
        val expected = 15_200L

        // Do
        viewModel.placeCaret((viewModel.state.value as DebtEntryUiState.Ready).amount.value, 1)
        viewModel.type(5)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single().amountMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN field tapped besides the amount EXPECT typing at the end again`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.GIVE))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.type(1, 2)
        advanceUntilIdle()
        viewModel.placeCaret((viewModel.state.value as DebtEntryUiState.Ready).amount.value, 1)
        val expected = 12_500L

        // Do
        viewModel.openKeypad()
        viewModel.type(5)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single().amountMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new debt of a person is opened EXPECT nothing to lose`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val viewModel = viewModel(DebtEntryTarget.New(person))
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
    fun `WHEN an amount of a debt is typed EXPECT it would be lost`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val viewModel = viewModel(DebtEntryTarget.New(person))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = true

        // Do
        viewModel.type(5)
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed debt is discarded EXPECT nothing to lose`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val viewModel = viewModel(DebtEntryTarget.New(person))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        viewModel.type(5)
        viewModel.discard()
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a debt is opened for edit EXPECT nothing to lose`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val id = operations.create(OperationInput(today, OperationDetails.Debt(card, 5_000, DebtDirection.GIVEN, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.Edit(id))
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
    fun `WHEN the direction of an edited debt changes EXPECT it would be lost`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val id = operations.create(OperationInput(today, OperationDetails.Debt(card, 5_000, DebtDirection.GIVEN, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.Edit(id))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = true

        // Do
        viewModel.setSegment(DebtEntryKind.TAKE.ordinal)
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the cursor is moved inside a debt amount EXPECT nothing to lose`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val id = operations.create(OperationInput(today, OperationDetails.Debt(card, 2_300, DebtDirection.GIVEN, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.Edit(id))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        viewModel.placeCaret((viewModel.state.value as DebtEntryUiState.Ready).amount.value, 1)
        advanceUntilIdle()
        val actual = viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a digit is typed in the middle of a debt amount EXPECT it would be lost`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val person = payees.create("Арам")
        val id = operations.create(OperationInput(today, OperationDetails.Debt(card, 2_300, DebtDirection.GIVEN, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.Edit(id))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = "253" to true

        // Do
        viewModel.placeCaret((viewModel.state.value as DebtEntryUiState.Ready).amount.value, 1)
        viewModel.type(5)
        advanceUntilIdle()
        val actual = (viewModel.state.value as DebtEntryUiState.Ready).amount.value to viewModel.edited.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the write fails not with a domain error EXPECT the editor free and a message`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val person = payees.create("Арам")
        val broken = object : OperationRepository by operations {
            override suspend fun create(input: OperationInput, externalRef: ExternalRef?, originalPayee: String?, recurringOperationId: RecurringOperationId?) = error("broken storage")
        }
        val viewModel = DebtEntryViewModel(DebtEntryTarget.New(person, DebtEntryKind.GIVE), broken, recurring, accounts, categories, payees, { flowOf(today) }, deletion, noPrefill, defaultAccount)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.type(5)
        val expected = false to "Не удалось сохранить долг"

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = viewModel.saving.value to viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the user returns a dollar debt from a dram account EXPECT a given debt`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(dollars, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(card, 700, DebtDirection.GIVEN, person)

        // Do
        viewModel.selectAccount(card)
        advanceUntilIdle()
        viewModel.type(7)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single { it.amountMinor == 700L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the user returns a dram debt from a dollar account EXPECT a given debt`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(card, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(dollars, 700, DebtDirection.GIVEN, person)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.type(7)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single { it.amountMinor == 700L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dollar debt is returned to a dram account the user owes in EXPECT a received debt`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(dollars, 10_000, DebtDirection.GIVEN, person), null, emptySet()))
        operations.create(OperationInput(today, OperationDetails.Debt(card, 5_000, DebtDirection.RECEIVED, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(card, 700, DebtDirection.RECEIVED, person)

        // Do
        viewModel.selectAccount(card)
        advanceUntilIdle()
        viewModel.type(7)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single { it.amountMinor == 700L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dram debt is returned to a dollar account the user owes in EXPECT a received debt`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(card, 10_000, DebtDirection.GIVEN, person), null, emptySet()))
        operations.create(OperationInput(today, OperationDetails.Debt(dollars, 5_000, DebtDirection.RECEIVED, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(dollars, 700, DebtDirection.RECEIVED, person)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.type(7)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single { it.amountMinor == 700L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN return is chosen on the form and then a dram account EXPECT the money goes the chosen way`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(dollars, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        operations.create(OperationInput(today, OperationDetails.Debt(card, 5_000, DebtDirection.GIVEN, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.GIVE))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(card, 700, DebtDirection.GIVEN, person)

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        viewModel.setSegment(DebtEntryKind.RETURN.ordinal)
        advanceUntilIdle()
        viewModel.selectAccount(card)
        advanceUntilIdle()
        viewModel.type(7)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single { it.amountMinor == 700L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN return is chosen on a dram account and the debt is in dollars EXPECT a given debt`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(dollars, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        defaultAccount.set(card)
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.GIVE))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(card, 700, DebtDirection.GIVEN, person)

        // Do
        viewModel.setSegment(DebtEntryKind.RETURN.ordinal)
        advanceUntilIdle()
        viewModel.type(7)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single { it.amountMinor == 700L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN return of a dollar debt is opened with a dram default account EXPECT the dollar account`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(dollars, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        defaultAccount.set(card)
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(dollars, 700, DebtDirection.GIVEN, person)

        // Do
        viewModel.type(7)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single { it.amountMinor == 700L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a return written the wrong way is edited to given EXPECT the money turned`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(dollars, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        val wrong = operations.create(OperationInput(today, OperationDetails.Debt(card, 700, DebtDirection.RECEIVED, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.Edit(wrong))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(card, 700, DebtDirection.GIVEN, person)

        // Do
        viewModel.setSegment(DebtEntryKind.RETURN.ordinal)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single { it.accountId == card }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dollar debt is returned from a dram account EXPECT the note naming the dollar account`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(dollars, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected: String? = "Долг 100,00\u00A0$ так не закроется — выберите счёт «Dollars»"

        // Do
        viewModel.selectAccount(card)
        advanceUntilIdle()
        val actual = (viewModel.state.value as DebtEntryUiState.Ready).otherCurrencyNote

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no open dollar account EXPECT the note without an account`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(dollars, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        accounts.update(dollars, dollarInput.copy(archived = true))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected: String? = "Долг 100,00\u00A0$ так не закроется: останется отдельной строкой"

        // Do
        viewModel.selectAccount(card)
        advanceUntilIdle()
        val actual = (viewModel.state.value as DebtEntryUiState.Ready).otherCurrencyNote

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dollar debt is returned from the dollar account EXPECT no note`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(dollars, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected: String? = null

        // Do
        viewModel.selectAccount(dollars)
        advanceUntilIdle()
        val actual = (viewModel.state.value as DebtEntryUiState.Ready).otherCurrencyNote

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dollar debt is returned from a dram account EXPECT the form says the user returns`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(dollars, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Triple("Вернул", "Вы возвращаете", AmountFieldKind.Expense)

        // Do
        viewModel.selectAccount(card)
        advanceUntilIdle()
        val actual = (viewModel.state.value as DebtEntryUiState.Ready).let { Triple(it.segments[2], it.amount.label, it.amount.kind) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dollar debt was partly returned in drams EXPECT the next return is given too`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(planDate, OperationDetails.Debt(dollars, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        operations.create(OperationInput(today, OperationDetails.Debt(card, 5_000, DebtDirection.GIVEN, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(card, 700, DebtDirection.GIVEN, person)

        // Do
        viewModel.selectAccount(card)
        viewModel.type(7)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single { it.amountMinor == 700L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN return is chosen before the person the user owes EXPECT a given debt`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(card, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New())
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(card, 700, DebtDirection.GIVEN, person)

        // Do
        viewModel.setSegment(DebtEntryKind.RETURN.ordinal)
        viewModel.selectPerson(person)
        viewModel.selectAccount(card)
        viewModel.type(7)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single { it.amountMinor == 700L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the user returns and the person is changed to one without debts EXPECT a given debt`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        val karen = payees.create("Карен")
        operations.create(OperationInput(today, OperationDetails.Debt(card, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(card, 700, DebtDirection.GIVEN, karen)

        // Do
        viewModel.selectPerson(karen)
        viewModel.type(7)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single { it.amountMinor == 700L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the debt turns around while the return is open EXPECT the money goes the chosen way`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(card, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = OperationDetails.Debt(card, 700, DebtDirection.GIVEN, person)

        // Do
        operations.create(OperationInput(today, OperationDetails.Debt(card, 30_000, DebtDirection.GIVEN, person), null, emptySet()))
        advanceUntilIdle()
        viewModel.type(7)
        viewModel.save()
        advanceUntilIdle()
        val actual = debts().single { it.amountMinor == 700L }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN drams are moved to the dollar account and the debt returned from it EXPECT the debt closed and balances right`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(dollars, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        operations.create(OperationInput(today, OperationDetails.Transfer(card, 4_000_000, dollars, 10_000, null), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = mapOf(card to -4_000_000L, dollars to 10_000L) to listOf(0L)

        // Do
        viewModel.type(1, 0, 0)
        viewModel.save()
        advanceUntilIdle()
        val balances = accounts.observeBalances(today).first().associate { it.accountId to it.balance.amountMinor }
        val currencies = accounts.observeAccounts().first().associate { it.id to it.currency }
        val people = DebtLedger.people(operations.observeOperations().first(), currencies, payees.observePayees().first(), today)
        val actual = balances to people.single().balances.map { it.saldoMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the dollar account is archived and the debt returned through a new one EXPECT the debt closed and balances right`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(dollarInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(dollars, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        accounts.update(dollars, dollarInput.copy(archived = true))
        val exchange = accounts.create(dollarInput.copy(name = "Exchange"))
        operations.create(OperationInput(today, OperationDetails.Transfer(card, 4_000_000, exchange, 10_000, null), null, emptySet()))
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.RETURN))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = mapOf(card to -4_000_000L, dollars to 10_000L, exchange to 0L) to listOf(0L)

        // Do
        viewModel.type(1, 0, 0)
        viewModel.save()
        advanceUntilIdle()
        accounts.update(exchange, dollarInput.copy(name = "Exchange", archived = true))
        val balances = accounts.observeBalances(today).first().associate { it.accountId to it.balance.amountMinor }
        val currencies = accounts.observeAccounts().first().associate { it.id to it.currency }
        val people = DebtLedger.people(operations.observeOperations().first(), currencies, payees.observePayees().first(), today)
        val actual = balances to people.single().balances.map { it.saldoMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chosen person was merged before saving EXPECT them named, the rest kept and saved with another one`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val gone = payees.create("Арам")
        val person = payees.create("Арам Г.")
        val viewModel = viewModel(DebtEntryTarget.New(gone, DebtEntryKind.GIVE))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.type(2, 0)
        payees.merge(gone, person)
        advanceUntilIdle()
        val expected = Triple(
            "Человек удалён или объединён с другим — выберите заново", 0, OperationDetails.Debt(card, 2_000, DebtDirection.GIVEN, person),
        )

        // Do
        viewModel.save()
        advanceUntilIdle()
        val message = viewModel.messages.first()
        val written = debts().size
        viewModel.selectPerson(person)
        viewModel.save()
        advanceUntilIdle()
        val actual = Triple(message, written, debts().single())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chosen account was deleted before saving EXPECT it named, the rest kept and saved with another one`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val gone = accounts.create(cardInput.copy(name = "Старая карта"))
        val person = payees.create("Арам")
        val viewModel = viewModel(DebtEntryTarget.New(person, DebtEntryKind.GIVE))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.type(2, 0)
        viewModel.selectAccount(gone)
        accounts.delete(gone)
        advanceUntilIdle()
        val expected = Triple("Счёт удалён — выберите заново", 0, OperationDetails.Debt(card, 2_000, DebtDirection.GIVEN, person))

        // Do
        viewModel.save()
        advanceUntilIdle()
        val message = viewModel.messages.first()
        val written = debts().size
        viewModel.selectAccount(card)
        viewModel.save()
        advanceUntilIdle()
        val actual = Triple(message, written, debts().single())

        // Check
        assertEquals(expected, actual)
    }
}
