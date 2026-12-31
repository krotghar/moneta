package app.moneta.feature.operations.recurring

import app.moneta.core.model.recurring.KeptPayments
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.recurring.ScheduleChange
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.rates.PrefillResult
import app.moneta.core.rates.PrefillDirection
import app.moneta.core.rates.AmountPrefill
import app.moneta.core.model.money.Money
import app.moneta.core.model.common.DefaultAccountPreference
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
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.operation.OperationInput
import app.moneta.feature.operations.picker.PayeePick
import app.moneta.core.model.money.FixedDecimal
import app.moneta.feature.operations.recurring.logic.RecurringFormState
import app.moneta.feature.operations.recurring.logic.RuleEnding
import app.moneta.feature.operations.recurring.logic.RuleKind
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.navigation.RecurringFormRoute
import java.util.Properties
import app.moneta.feature.operations.entry.logic.AmountSlot
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid
import kotlinx.coroutines.test.TestScope
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.payeeId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import org.koin.dsl.module

private val AMD = CurrencyCode("AMD")
private val today = LocalDate(2026, 12, 1)
private val cardInput = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, today, null)
private val monthly = RecurrenceRule(LocalDate(2026, 12, 10), null, PeriodUnit.MONTH, 1, monthDay = 10)
private val noPrefill = object : AmountPrefill {
    override suspend fun prefill(accountId: AccountId, original: Money, date: LocalDate, direction: PrefillDirection): PrefillResult =
        PrefillResult.MissingRate(original.currency, date)
}

@OptIn(ExperimentalCoroutinesApi::class)
class RecurringViewModelsTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@RecurringViewModelsTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val day = MutableStateFlow(today)
    private val fixedToday = module { single<TodaySource> { TodaySource { day } } }
    private val application = koinApplication { modules(databaseModule(platform), fixedToday) }
    private val accounts = application.koin.get<AccountRepository>()
    private val categories = application.koin.get<CategoryRepository>()
    private val payees = application.koin.get<PayeeRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val rules = application.koin.get<RecurringOperationRepository>()
    private val defaultAccount = application.koin.get<DefaultAccountPreference>()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        application.close()
    }

    private val history = UndoHistory()
    private val edits = RuleEdits(rules, history)

    private fun formViewModel(route: RecurringFormRoute, repository: RecurringOperationRepository = rules) =
        RecurringFormViewModel(route, repository, accounts, categories, payees, operations, application.koin.get(), edits, noPrefill, defaultAccount)

    @Test
    fun `WHEN new rule typed and saved EXPECT monthly expense created on the default account`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = formViewModel(RecurringFormRoute())
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = RecurringOperationInput(
            OperationDetails.Expense(card, 1_200_000, null, null),
            null,
            RecurrenceRule(today, null, PeriodUnit.MONTH, 1, monthDay = 1),
            null,
        )

        // Do
        listOf(1, 2, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val saved = rules.observeRecurringOperations().first().single()
        val actual = RecurringOperationInput(saved.details, saved.comment, saved.rule, saved.trackFrom)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN most expenses were on another account EXPECT new rule starts from it`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val wallet = accounts.create(cardInput.copy(name = "Wallet"))
        operations.create(OperationInput(today, OperationDetails.Expense(wallet, 5_000, null, null), null, emptySet()))
        val viewModel = formViewModel(RecurringFormRoute())
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = wallet

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as RecurringFormUiState.Ready).form.accountId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN default account chosen EXPECT new rule starts from it`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val wallet = accounts.create(cardInput.copy(name = "Wallet"))
        operations.create(OperationInput(today, OperationDetails.Expense(wallet, 5_000, null, null), null, emptySet()))
        defaultAccount.set(card)
        val viewModel = formViewModel(RecurringFormRoute())
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = card

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as RecurringFormUiState.Ready).form.accountId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tapped inside the rule amount and digit typed EXPECT it inserted at the tap`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = formViewModel(RecurringFormRoute())
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        listOf(1, 2).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        val expected = 15_200L

        // Do
        viewModel.placeCaret(AmountSlot.From, 1)
        viewModel.onKey(KeypadKey.Digit(5))
        viewModel.save()
        advanceUntilIdle()
        val actual = (rules.observeRecurringOperations().first().single().details as OperationDetails.Expense).amountMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee with own category picked after category chosen EXPECT rule saved with the chosen category`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val food = categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null))
        val taxi = categories.create(CategoryInput(null, "Taxi", CategoryKind.EXPENSE, false, null, null))
        val shop = payees.create("Shop")
        operations.create(OperationInput(today, OperationDetails.Expense(card, 150_000, taxi, shop), null, emptySet()))
        val viewModel = formViewModel(RecurringFormRoute())
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.selectCategory(food)
        val expected = OperationDetails.Expense(card, 1_200_000, food, shop)

        // Do
        viewModel.applyPayee(PayeePick(shop, "Shop"))
        listOf(1, 2, 0, 0, 0).forEach { viewModel.onKey(KeypadKey.Digit(it)) }
        viewModel.save()
        advanceUntilIdle()
        val actual = rules.observeRecurringOperations().first().single().details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing rule step raised and saved EXPECT rule updated`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rules.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, null, null), null, monthly))
        val viewModel = formViewModel(RecurringFormRoute(recurringId = id.value.toString()))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = monthly.copy(step = 2)

        // Do
        viewModel.changeStep(1)
        viewModel.save()
        advanceUntilIdle()
        val actual = rules.observeRecurringOperations().first().single().rule

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN existing rule deleted EXPECT no rules left`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rules.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, null, null), null, monthly))
        val viewModel = formViewModel(RecurringFormRoute(recurringId = id.value.toString()))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = 0

        // Do
        viewModel.delete()
        advanceUntilIdle()
        val actual = rules.observeRecurringOperations().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule id is unknown EXPECT not found state`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = formViewModel(RecurringFormRoute(recurringId = Uuid.random().toString()))
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = RecurringFormUiState.NotFound

        // Do
        advanceUntilIdle()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule exists EXPECT it in the active list`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id: RecurringOperationId = rules.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, null, null), null, monthly))
        val viewModel = RecurringListViewModel(rules, accounts, categories, payees, application.koin.get())
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf(id)

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as RecurringListState.Ready).list.active.map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN opened for a loan account EXPECT transfer from the budget account prefilled with the next schedule payment`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val terms = LoanTerms(FixedDecimal.parse("12"), LocalDate(2026, 11, 20), 12, PeriodUnit.MONTH, false, null, null)
        val loan = accounts.create(AccountInput("Loan", AccountType.LOAN, AMD, false, false, -120_000_000, LocalDate(2026, 11, 20), terms))
        val viewModel = formViewModel(RecurringFormRoute(loanAccountId = loan.value.toString()))
        backgroundScope.launch { viewModel.state.collect {} }
        val payment = AmountExpression.ofMinor(10_661_855, 2)
        val expected = RecurringFormState.new(LocalDate(2026, 12, 20), card).copy(
            kind = RuleKind.Transfer,
            toAccountId = loan,
            amount = payment,
            toAmount = payment,
            comment = "Loan",
            monthDay = 20,
        )

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as RecurringFormUiState.Ready).form

        // Check
        assertEquals(expected, actual)
    }

    private fun TestScope.opened(
        route: RecurringFormRoute = RecurringFormRoute(),
        repository: RecurringOperationRepository = rules,
    ): RecurringFormViewModel {
        val viewModel = formViewModel(route, repository)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        return viewModel
    }

    private fun RecurringFormViewModel.ready() = state.value as RecurringFormUiState.Ready

    private suspend fun rule(card: AccountId, schedule: RecurrenceRule = monthly): RecurringOperationId =
        rules.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, null, null), null, schedule))

    private fun TestScope.submitted(viewModel: RecurringFormViewModel): RuleOutcome? {
        var outcome: RuleOutcome? = null
        viewModel.submit { outcome = it }
        advanceUntilIdle()
        return outcome
    }

    @Test
    fun `WHEN rule just opened EXPECT not dirty`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rule(card)
        val expected = false

        // Do
        val actual = opened(RecurringFormRoute(recurringId = id.value.toString())).ready().dirty

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount retyped as it was EXPECT dirty only while it differs`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rule(card)
        val viewModel = opened(RecurringFormRoute(recurringId = id.value.toString()))
        val expected = listOf(true, false)

        // Do
        viewModel.setAmountText(AmountSlot.From, "13000")
        advanceUntilIdle()
        val changed = viewModel.ready().dirty
        viewModel.setAmountText(AmountSlot.From, "12 000")
        advanceUntilIdle()
        val actual = listOf(changed, viewModel.ready().dirty)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN step text emptied EXPECT dirty`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rule(card)
        val viewModel = opened(RecurringFormRoute(recurringId = id.value.toString()))
        val expected = true

        // Do
        viewModel.setStepText("")
        advanceUntilIdle()
        val actual = viewModel.ready().dirty

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed fields submitted EXPECT rule written from them`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = opened()
        val expected = RecurringOperationInput(
            OperationDetails.Expense(card, 250_050, null, null),
            null,
            RecurrenceRule(LocalDate(2027, 1, 5), null, PeriodUnit.MONTH, 2, monthDay = 7, count = 4),
            null,
        )

        // Do
        viewModel.setAmountText(AmountSlot.From, "2 500,5")
        viewModel.setStepText("2")
        viewModel.setStartDateText("05.01.2027", LocalDate(2027, 1, 5))
        viewModel.setMonthDay(7)
        viewModel.setEnding(RuleEnding.Count)
        viewModel.setCountText("4")
        submitted(viewModel)
        val saved = rules.observeRecurringOperations().first().single()
        val actual = RecurringOperationInput(saved.details, saved.comment, saved.rule, saved.trackFrom)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new rule submitted EXPECT saved id and the form clean on that rule`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = opened()
        viewModel.setAmountText(AmountSlot.From, "100")

        // Do
        val outcome = submitted(viewModel)
        val id = rules.observeRecurringOperations().first().single().id
        val expected = Triple(RuleOutcome.Saved(id), true, false)
        val actual = Triple(outcome, viewModel.ready().isEdit, viewModel.ready().dirty)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved form changed and submitted again EXPECT the same rule updated`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = opened()
        viewModel.setAmountText(AmountSlot.From, "100")
        submitted(viewModel)
        val expected = listOf(20_000L)

        // Do
        viewModel.setAmountText(AmountSlot.From, "200")
        submitted(viewModel)
        val actual = rules.observeRecurringOperations().first().map { (it.details as OperationDetails.Expense).amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    private fun TestScope.invalid(expected: RuleOutcome, prepare: RecurringFormViewModel.() -> Unit) {
        // Prepare
        val viewModel = opened()
        viewModel.setAmountText(AmountSlot.From, "100")

        // Do
        viewModel.prepare()
        val actual = submitted(viewModel)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount not entered EXPECT amount field named`() = runTest(dispatcher) {
        accounts.create(cardInput)
        invalid(RuleOutcome.Invalid(RuleField.Amount, "Введите сумму")) { setAmountText(AmountSlot.From, "") }
    }

    @Test
    fun `WHEN amount text unreadable EXPECT amount field named`() = runTest(dispatcher) {
        accounts.create(cardInput)
        invalid(RuleOutcome.Invalid(RuleField.Amount, "Введите сумму")) { setAmountText(AmountSlot.From, "1,234") }
    }

    @Test
    fun `WHEN amount is zero EXPECT amount field named`() = runTest(dispatcher) {
        accounts.create(cardInput)
        invalid(RuleOutcome.Invalid(RuleField.Amount, "Сумма должна быть больше нуля")) { setAmountText(AmountSlot.From, "0") }
    }

    @Test
    fun `WHEN step is zero EXPECT step field named`() = runTest(dispatcher) {
        accounts.create(cardInput)
        invalid(RuleOutcome.Invalid(RuleField.Step, "Интервал — от 1")) { setStepText("0") }
    }

    @Test
    fun `WHEN count is one EXPECT count field named`() = runTest(dispatcher) {
        accounts.create(cardInput)
        invalid(RuleOutcome.Invalid(RuleField.Count, "Сколько раз — от 2")) {
            setEnding(RuleEnding.Count)
            setCountText("1")
        }
    }

    @Test
    fun `WHEN end date text is not a date EXPECT end field named and not saved as endless`() = runTest(dispatcher) {
        accounts.create(cardInput)
        invalid(RuleOutcome.Invalid(RuleField.EndDate, "Не похоже на дату, например 24.12")) {
            setEnding(RuleEnding.Date)
            setEndDateText("31.02", null)
        }
    }

    @Test
    fun `WHEN start date text is empty EXPECT start field named`() = runTest(dispatcher) {
        accounts.create(cardInput)
        invalid(RuleOutcome.Invalid(RuleField.StartDate, "Укажите дату")) { setStartDateText("", null) }
    }

    @Test
    fun `WHEN end is before the start EXPECT no dates on the end field`() = runTest(dispatcher) {
        accounts.create(cardInput)
        invalid(RuleOutcome.Invalid(RuleField.EndDate, "По этим условиям нет ни одной даты")) {
            setEnding(RuleEnding.Date)
            setEndDateText("01.11.2026", LocalDate(2026, 11, 1))
        }
    }

    @Test
    fun `WHEN no chosen weekday falls before the end EXPECT no dates on the end field`() = runTest(dispatcher) {
        accounts.create(cardInput)
        invalid(RuleOutcome.Invalid(RuleField.EndDate, "По этим условиям нет ни одной даты")) {
            setInterval(PeriodUnit.WEEK)
            toggleWeekday(DayOfWeek.FRIDAY)
            toggleWeekday(today.dayOfWeek)
            setEnding(RuleEnding.Date)
            setEndDateText("02.12.2026", LocalDate(2026, 12, 2))
        }
    }

    @Test
    fun `WHEN invalid form saved from the phone EXPECT its message and not closed`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = opened()
        val expected = "Введите сумму"

        // Do
        viewModel.save()
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    private suspend fun storedRules() = rules.observeRecurringOperations().first()

    private suspend fun stored(id: RecurringOperationId) = storedRules().single { it.id == id }.let {
        RecurringOperationInput(it.details, it.comment, it.rule, it.trackFrom)
    }

    private fun TestScope.undo() {
        launch { history.undoLast() }
        advanceUntilIdle()
        runCurrent()
    }

    private fun TestScope.existing(id: RecurringOperationId) = opened(RecurringFormRoute(recurringId = id.value.toString()))

    @Test
    fun `WHEN creation taken back EXPECT no rules`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = opened()
        viewModel.setAmountText(AmountSlot.From, "100")
        submitted(viewModel)
        val expected = 0

        // Do
        undo()
        val actual = storedRules().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN removal taken back EXPECT the rule back with its posted repeat still handled`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rule(card)
        rules.post(id, monthly.startDate, OperationInput(monthly.startDate, OperationDetails.Expense(card, 1_200_000, null, null), null, emptySet()))
        val viewModel = existing(id)
        viewModel.remove {}
        advanceUntilIdle()
        val expected = listOf(id) to setOf(OccurrenceKey(id, monthly.startDate))

        // Do
        undo()
        val actual = storedRules().map { it.id } to rules.observeHandled().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN removal from the phone taken back EXPECT the rule back with its posted repeat still handled`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rule(card)
        rules.post(id, monthly.startDate, OperationInput(monthly.startDate, OperationDetails.Expense(card, 1_200_000, null, null), null, emptySet()))
        val viewModel = existing(id)
        viewModel.delete()
        advanceUntilIdle()
        val expected = listOf(0, listOf(id), setOf(OccurrenceKey(id, monthly.startDate)))

        // Do
        val removed = storedRules().size
        undo()
        val actual = listOf(removed, storedRules().map { it.id }, rules.observeHandled().first())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN removal of a waiting rule taken back EXPECT its date awaited once`() = runTest(dispatcher) {
        // Prepare
        val past = RecurrenceRule(LocalDate(2026, 11, 20), null, PeriodUnit.MONTH, 1, monthDay = 20)
        val id = rule(accounts.create(cardInput), past)
        val viewModel = existing(id)
        viewModel.delete()
        advanceUntilIdle()
        val expected = listOf(OccurrenceKey(id, past.startDate))

        // Do
        undo()
        val actual = RecurringPlan.expected(storedRules(), rules.observeHandled().first(), today).map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN removal from the phone fails EXPECT the message and the form open`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val failing = Failing()
        val viewModel = opened(RecurringFormRoute(recurringId = id.value.toString()), failing)
        failing.writes = true
        var closed = false
        backgroundScope.launch { viewModel.closed.collect { closed = true } }
        val expected = "Не удалось удалить правило" to false

        // Do
        viewModel.delete()
        settle()
        val actual = viewModel.messages.first() to closed

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN calendar month switched off after a typed step EXPECT 30 days shown and written`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val viewModel = existing(id)
        viewModel.setStepText("3")
        val expected = "30" to 30

        // Do
        viewModel.setCalendarMonth(false)
        settle()
        val shown = viewModel.ready().text(RuleField.Step)
        submitted(viewModel)
        val actual = shown to stored(id).rule.step

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sheet of the amounts is dropped EXPECT both amounts back and the form clean`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(cardInput.copy(name = "Dollars", currency = CurrencyCode("USD")))
        val viewModel = existing(rules.create(RecurringOperationInput(OperationDetails.Transfer(card, 4_000_000, dollars, 10_000, null), null, monthly)))
        val kept = checkNotNull(viewModel.amounts())
        viewModel.focus(AmountSlot.From)
        viewModel.onKey(KeypadKey.Digit(5))
        viewModel.focus(AmountSlot.To)
        viewModel.onKey(KeypadKey.Digit(7))
        settle()
        val expected = listOf(AmountExpression.ofMinor(4_000_000, 2), AmountExpression.ofMinor(10_000, 2), false)

        // Do
        viewModel.putBack(kept)
        settle()
        val actual = viewModel.ready().let { listOf(it.form.amount, it.form.toAmount, it.dirty) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount typed on the keypad and saved EXPECT it written`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rule(card)
        val viewModel = existing(id)
        viewModel.clearAmount()
        "220000".forEach { viewModel.onKey(KeypadKey.Digit(it.digitToInt())) }
        viewModel.onKey(KeypadKey.Plus)
        "5000".forEach { viewModel.onKey(KeypadKey.Digit(it.digitToInt())) }
        val expected: OperationDetails = OperationDetails.Expense(card, 22_500_000, null, null)

        // Do
        submitted(viewModel)
        val actual = stored(id).details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN removal of a rule with a deleted account taken back EXPECT both back`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = existing(rule(card))
        viewModel.remove {}
        advanceUntilIdle()
        accounts.delete(card)
        val expected = listOf(card) to 1

        // Do
        undo()
        val actual = accounts.observeAccounts().first().map { it.id } to storedRules().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edit of amount and schedule taken back EXPECT both and trackFrom as before`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rules.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, null, null), null, monthly, today))
        val expected = stored(id)
        val viewModel = existing(id)
        viewModel.setAmountText(AmountSlot.From, "500")
        viewModel.setStepText("2")
        submitted(viewModel)

        // Do
        undo()
        val actual = stored(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the comment after the edit EXPECT undo to keep it`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rule(card)
        val viewModel = existing(id)
        viewModel.setAmountText(AmountSlot.From, "500")
        viewModel.setComment("Mine")
        submitted(viewModel)
        rules.update(id, stored(id).copy(comment = "Theirs"))
        val expected = RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, null, null), "Theirs", monthly)

        // Do
        undo()
        val actual = stored(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule saved from the phone EXPECT nothing to take back`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = opened()
        viewModel.setAmountText(AmountSlot.From, "100")
        val expected = 1

        // Do
        viewModel.save()
        advanceUntilIdle()
        undo()
        val actual = storedRules().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN submitted twice during one write EXPECT one rule and an answer to each`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = opened()
        viewModel.setAmountText(AmountSlot.From, "100")
        val answers = mutableListOf<RuleOutcome>()

        // Do
        viewModel.submit { answers += it }
        viewModel.submit { answers += it }
        advanceUntilIdle()
        val id = storedRules().single().id
        val expected = listOf<RuleOutcome>(RuleOutcome.Saved(id), RuleOutcome.Saved(id))

        // Check
        assertEquals(expected, answers)
    }

    @Test
    fun `WHEN the rule was deleted while the form was open EXPECT submit refused`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rule(card)
        val viewModel = existing(id)
        rules.delete(id)
        val expected = RuleOutcome.Failed("Правило уже удалено")

        // Do
        val actual = submitted(viewModel)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a name nobody has typed as payee EXPECT it created with the rule`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = opened()
        viewModel.setAmountText(AmountSlot.From, "100")
        viewModel.setPayeeText(" Shop ")

        // Do
        submitted(viewModel)
        val shop = payees.observePayees().first().single()
        val expected = "Shop" to shop.id
        val actual = shop.name to (storedRules().single().details as OperationDetails.Expense).payeeId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payee was merged while the form was open EXPECT it named, the rest kept and saved with another one`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val gone = payees.create("Shop")
        val shop = payees.create("Магазин")
        val viewModel = opened()
        viewModel.setAmountText(AmountSlot.From, "100")
        viewModel.applyPayee(PayeePick(gone, "Shop"))
        payees.merge(gone, shop)
        settle()
        val text = "Получатель удалён или объединён с другим — выберите заново"
        val expected = listOf(RuleOutcome.Invalid(RuleField.Payee, text), text, 0, OperationDetails.Expense(card, 10_000, null, shop))

        // Do
        val refused = submitted(viewModel)
        viewModel.save()
        advanceUntilIdle()
        val message = viewModel.messages.first()
        val written = storedRules().size
        viewModel.applyPayee(PayeePick(shop, "Магазин"))
        submitted(viewModel)
        val actual = listOf(refused, message, written, storedRules().single().details)

        // Check
        assertEquals(expected, actual)
    }

    private fun refusedWithGoneAccount(field: RuleField, choose: (RecurringFormViewModel, gone: AccountId) -> Unit) = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val gone = accounts.create(cardInput.copy(name = "Старая карта"))
        val viewModel = opened()
        viewModel.setAmountText(AmountSlot.From, "100")
        choose(viewModel, gone)
        accounts.delete(gone)
        settle()
        val expected = RuleOutcome.Invalid(field, "Счёт удалён — выберите заново") to 0

        // Do
        val refused = submitted(viewModel)
        val actual = refused to storedRules().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account was deleted while the form was open EXPECT its field named`() =
        refusedWithGoneAccount(RuleField.Account) { form, gone -> form.selectAccount(gone) }

    @Test
    fun `WHEN the target account was deleted while the form was open EXPECT its field named`() =
        refusedWithGoneAccount(RuleField.ToAccount) { form, gone ->
            form.setKind(RuleKind.Transfer)
            form.selectToAccount(gone)
        }

    @Test
    fun `WHEN payee of an open income or debt rule merged EXPECT the form of the phone saved with the one it went into`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val gone = payees.create("Shop")
        val other = payees.create("Other")
        val ids = listOf(
            OperationDetails.Income(card, 1_200, null, gone), OperationDetails.Debt(card, 1_200, DebtDirection.GIVEN, gone),
        ).map { rules.create(RecurringOperationInput(it, null, monthly)) }
        val source = operations.create(OperationInput(today, OperationDetails.Income(card, 1_200, null, gone), null, emptySet()))
        val forms = ids.map { existing(it) } + opened(RecurringFormRoute(fromOperationId = source.value.toString()))
        payees.merge(gone, other)
        settle()
        val expected = List(3) { "typed" to other }

        // Do
        forms.forEach { form ->
            form.setComment("typed")
            form.save()
            settle()
        }
        val actual = storedRules().map { it.comment to it.details.payeeId() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payee of a rule changed and the old one merged since EXPECT undo to bring it back`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val old = payees.create("Shop")
        val other = payees.create("Other")
        val id = rules.create(RecurringOperationInput(OperationDetails.Expense(card, 1_200_000, null, old), null, monthly))
        val viewModel = existing(id)
        viewModel.applyPayee(PayeePick(other, "Other"))
        submitted(viewModel)
        payees.merge(old, other)
        val expected = old to setOf(old, other)

        // Do
        undo()
        val actual = (stored(id).details as OperationDetails.Expense).payeeId to payees.observePayees().first().map { it.id }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a known payee typed in another case EXPECT it taken and none created`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val shop = payees.create("Shop")
        val viewModel = opened()
        viewModel.setAmountText(AmountSlot.From, "100")
        val expected = listOf(shop) to shop

        // Do
        viewModel.setPayeeText("shop")
        submitted(viewModel)
        val actual = payees.observePayees().first().map { it.id } to (storedRules().single().details as OperationDetails.Expense).payeeId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN opened from an operation and submitted EXPECT the rule of its payment`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val details = OperationDetails.Expense(card, 4_000, null, null)
        val operation = operations.create(OperationInput(today, details, "Sub", emptySet()))
        val viewModel = opened(RecurringFormRoute(fromOperationId = operation.value.toString(), unit = PeriodUnit.WEEK.name, step = 2))
        val start = LocalDate(2026, 12, 15)
        val rule = RecurrenceRule(start, null, PeriodUnit.WEEK, 2, weekdays = setOf(today.dayOfWeek))
        val expected = RecurringOperationInput(details, "Sub", rule)

        // Do
        submitted(viewModel)
        val actual = stored(storedRules().single().id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN opened for a loan and submitted EXPECT a transfer to the loan`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val terms = LoanTerms(FixedDecimal.parse("12"), LocalDate(2026, 11, 20), 12, PeriodUnit.MONTH, false, null, null)
        val loan = accounts.create(AccountInput("Loan", AccountType.LOAN, AMD, false, false, -120_000_000, LocalDate(2026, 11, 20), terms))
        val viewModel = opened(RecurringFormRoute(loanAccountId = loan.value.toString()))
        val expected: OperationDetails = OperationDetails.Transfer(card, 10_661_855, loan, 10_661_855, null)

        // Do
        submitted(viewModel)
        val actual = storedRules().single().details

        // Check
        assertEquals(expected, actual)
    }

    private suspend fun amountOf(id: RecurringOperationId) = (stored(id).details as OperationDetails.Expense).amountMinor

    /** A form opened on a rule of 12 000, which then gets [theirs] from the family. */
    private suspend fun TestScope.openedThenChanged(
        theirs: (RecurringOperationInput) -> RecurringOperationInput,
    ): Pair<RecurringOperationId, RecurringFormViewModel> {
        val id = rule(accounts.create(cardInput))
        val viewModel = existing(id)
        rules.update(id, theirs(stored(id)))
        advanceUntilIdle()
        return id to viewModel
    }

    private fun RecurringOperationInput.amount(minor: Long) = copy(details = (details as OperationDetails.Expense).copy(amountMinor = minor))

    @Test
    fun `WHEN the family changed the amount and the comment is edited here EXPECT both kept`() = runTest(dispatcher) {
        // Prepare
        val (id, viewModel) = openedThenChanged { it.amount(900_000) }
        val expected = 900_000L to "Mine"

        // Do
        viewModel.setComment("Mine")
        submitted(viewModel)
        val actual = amountOf(id) to stored(id).comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the schedule and the amount is edited here EXPECT both kept`() = runTest(dispatcher) {
        // Prepare
        val theirs = monthly.copy(step = 3)
        val (id, viewModel) = openedThenChanged { it.copy(rule = theirs, trackFrom = LocalDate(2027, 1, 1)) }
        val expected = Triple(50_000L, theirs, LocalDate(2027, 1, 1))

        // Do
        viewModel.setAmountText(AmountSlot.From, "500")
        submitted(viewModel)
        val actual = Triple(amountOf(id), stored(id).rule, stored(id).trackFrom)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the category and the amount is edited here EXPECT both kept`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null))
        val (id, viewModel) = openedThenChanged { it.copy(details = (it.details as OperationDetails.Expense).copy(categoryId = food)) }
        val expected = 50_000L to food

        // Do
        viewModel.setAmountText(AmountSlot.From, "500")
        submitted(viewModel)
        val actual = amountOf(id) to (stored(id).details as OperationDetails.Expense).categoryId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN both changed the amount EXPECT the one saved here`() = runTest(dispatcher) {
        // Prepare
        val (id, viewModel) = openedThenChanged { it.amount(900_000) }
        val expected = 50_000L

        // Do
        viewModel.setAmountText(AmountSlot.From, "500")
        submitted(viewModel)
        val actual = amountOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved over the family's edit EXPECT the form to show it`() = runTest(dispatcher) {
        // Prepare
        val (_, viewModel) = openedThenChanged { it.amount(900_000) }
        val expected = AmountExpression.ofMinor(900_000, 2).display to false

        // Do
        viewModel.setComment("Mine")
        submitted(viewModel)
        val actual = viewModel.ready().text(RuleField.Amount) to viewModel.ready().dirty

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN undone after saving over the family's edit EXPECT that edit untouched`() = runTest(dispatcher) {
        // Prepare
        val (id, viewModel) = openedThenChanged { it.amount(900_000) }
        viewModel.setComment("Mine")
        submitted(viewModel)
        val expected = 900_000L to null

        // Do
        undo()
        val actual = amountOf(id) to stored(id).comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family turned the rule into a transfer and the amount is edited here EXPECT refused and nothing written`() = runTest(dispatcher) {
        // Prepare
        val wallet = accounts.create(cardInput.copy(name = "Wallet"))
        val (id, viewModel) = openedThenChanged {
            val from = (it.details as OperationDetails.Expense).accountId
            it.copy(details = OperationDetails.Transfer(from, 1_200_000, wallet, 1_200_000, null))
        }
        val theirs = stored(id)
        viewModel.setAmountText(AmountSlot.From, "500")
        val expected = RuleOutcome.Failed("Правило изменили на другом устройстве — закройте и откройте заново") to theirs

        // Do
        val outcome = submitted(viewModel)
        val actual = outcome to stored(id)

        // Check
        assertEquals(expected, actual)
    }

    private fun TestScope.following(id: RecurringOperationId) = existing(id).also {
        it.followStored()
        advanceUntilIdle()
    }

    private fun TestScope.settle() {
        advanceUntilIdle()
        runCurrent()
    }

    @Test
    fun `WHEN a save is taken back EXPECT the open form to show the old value and the next save to keep it`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val viewModel = following(id)
        viewModel.setStepText("2")
        submitted(viewModel)
        undo()
        val expected = "1" to monthly.copy(monthDay = 20)

        // Do
        val shown = viewModel.ready().text(RuleField.Step)
        viewModel.setMonthDay(20)
        submitted(viewModel)
        val actual = shown to stored(id).rule

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the rule under an untouched form EXPECT the form to follow`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val viewModel = following(id)
        val expected = "3" to false

        // Do
        rules.update(id, stored(id).copy(rule = monthly.copy(step = 3)))
        settle()
        val actual = viewModel.ready().text(RuleField.Step) to viewModel.ready().dirty

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the step while the day is edited here EXPECT both kept`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val viewModel = following(id)
        viewModel.setMonthDay(20)
        rules.update(id, stored(id).copy(rule = monthly.copy(step = 3)))
        settle()
        val expected = monthly.copy(step = 3, monthDay = 20)

        // Do
        submitted(viewModel)
        val actual = stored(id).rule

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family moved the rule to another account while the amount is edited here EXPECT both kept`() = runTest(dispatcher) {
        // Prepare
        val wallet = accounts.create(cardInput.copy(name = "Wallet"))
        val (id, viewModel) = openedThenChanged {
            it.copy(details = (it.details as OperationDetails.Expense).copy(accountId = wallet))
        }
        val expected: OperationDetails = OperationDetails.Expense(wallet, 50_000, null, null)

        // Do
        viewModel.setAmountText(AmountSlot.From, "500")
        submitted(viewModel)
        val actual = stored(id).details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family moved the rule to another currency while the amount is edited here EXPECT refused`() = runTest(dispatcher) {
        // Prepare
        val dollars = accounts.create(cardInput.copy(name = "Dollars", currency = CurrencyCode("USD")))
        val (id, viewModel) = openedThenChanged {
            it.copy(details = (it.details as OperationDetails.Expense).copy(accountId = dollars, amountMinor = 3_000))
        }
        val theirs = stored(id)
        viewModel.setAmountText(AmountSlot.From, "500")
        val expected = RuleOutcome.Failed("Правило изменили на другом устройстве — закройте и откройте заново") to theirs

        // Do
        val outcome = submitted(viewModel)
        val actual = outcome to stored(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the day has changed since the card was opened EXPECT the new schedule tracked from tomorrow of the write`() = runTest(dispatcher) {
        // Prepare
        val id = rules.create(RecurringOperationInput(OperationDetails.Expense(accounts.create(cardInput), 1_200_000, null, null), null, monthly, today))
        val viewModel = existing(id)
        val later = LocalDate(2026, 12, 20)
        day.value = later
        settle()
        val expected = later to LocalDate(2026, 12, 21)

        // Do
        val shown = viewModel.ready().today
        viewModel.setStepText("2")
        submitted(viewModel)
        val actual = shown to stored(id).trackFrom

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the day of the month chosen and the start typed EXPECT the chosen day kept`() = runTest(dispatcher) {
        // Prepare
        val viewModel = existing(rule(accounts.create(cardInput)))
        val expected = 7

        // Do
        viewModel.setMonthDay(7)
        viewModel.setStartDateText("15.12.2026", LocalDate(2026, 12, 15))
        settle()
        val actual = viewModel.ready().form.monthDay

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the start date is typed through the day of the month EXPECT the chosen day kept`() = runTest(dispatcher) {
        // Prepare
        val schedule = RecurrenceRule(LocalDate(2026, 11, 10), null, PeriodUnit.MONTH, 1, monthDay = 1)
        val viewModel = existing(rule(accounts.create(cardInput), schedule))
        val expected = 1

        // Do
        viewModel.setStartDateText("1.12.2026", LocalDate(2026, 12, 1))
        viewModel.setStartDateText("15.12.2026", LocalDate(2026, 12, 15))
        settle()
        val actual = viewModel.ready().form.monthDay

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN weekdays chosen and the start typed EXPECT the chosen weekdays kept`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val viewModel = opened()
        viewModel.setInterval(PeriodUnit.WEEK)
        viewModel.toggleWeekday(DayOfWeek.FRIDAY)
        viewModel.toggleWeekday(today.dayOfWeek)
        viewModel.toggleWeekday(today.dayOfWeek)
        viewModel.toggleWeekday(DayOfWeek.FRIDAY)
        val expected = setOf(today.dayOfWeek)

        // Do
        viewModel.setStartDateText("3.12.2026", LocalDate(2026, 12, 3))
        settle()
        val actual = viewModel.ready().form.weekdays

        // Check
        assertEquals(expected, actual)
    }

    /** Fails as the database of the browser does: not with an `Exception`. */
    private inner class Failing(private val real: RecurringOperationRepository = rules) : RecurringOperationRepository by real {
        var writes = false
        var readsAfterWrite = false
        private var written = false

        override suspend fun create(input: RecurringOperationInput, externalRef: ExternalRef?): RecurringOperationId {
            if (writes) throw Error("db")
            return real.create(input, externalRef).also { written = true }
        }

        override suspend fun update(id: RecurringOperationId, input: RecurringOperationInput, putBack: Boolean, keepWaiting: List<LocalDate>) {
            if (writes) throw Error("db")
            real.update(id, input, putBack, keepWaiting)
            written = true
        }

        override suspend fun delete(id: RecurringOperationId) {
            if (writes) throw Error("db")
            real.delete(id)
        }

        override fun observeRecurringOperation(id: RecurringOperationId): Flow<RecurringOperation?> {
            if (readsAfterWrite && written) throw Error("db")
            return real.observeRecurringOperation(id)
        }
    }

    @Test
    fun `WHEN the write fails EXPECT one answer and the next try saved`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val failing = Failing()
        val viewModel = opened(repository = failing)
        viewModel.setAmountText(AmountSlot.From, "100")
        failing.writes = true
        val answers = mutableListOf<RuleOutcome>()

        // Do
        viewModel.submit { answers += it }
        settle()
        failing.writes = false
        viewModel.submit { answers += it }
        settle()
        val expected = listOf(RuleOutcome.Failed("Не удалось сохранить правило"), RuleOutcome.Saved(storedRules().single().id))

        // Check
        assertEquals(expected, answers)
    }

    @Test
    fun `WHEN the rule cannot be read back after the write EXPECT saved and no second rule`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput)
        val failing = Failing()
        val viewModel = opened(repository = failing)
        viewModel.setAmountText(AmountSlot.From, "100")
        failing.readsAfterWrite = true
        val answers = mutableListOf<RuleOutcome>()

        // Do
        viewModel.submit { answers += it }
        settle()
        failing.readsAfterWrite = false
        viewModel.submit { answers += it }
        settle()
        val id = storedRules().single().id
        val expected = listOf<RuleOutcome>(RuleOutcome.Saved(id), RuleOutcome.Saved(id))

        // Check
        assertEquals(expected, answers)
    }

    @Test
    fun `WHEN the deletion fails EXPECT one answer and the next try done`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val failing = Failing()
        val viewModel = opened(RecurringFormRoute(recurringId = id.value.toString()), failing)
        failing.writes = true
        val answers = mutableListOf<String?>()
        val expected = listOf("Не удалось удалить правило", null) to 0

        // Do
        viewModel.remove { answers += it }
        settle()
        failing.writes = false
        viewModel.remove { answers += it }
        settle()
        val actual = answers to storedRules().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the kind went to a transfer and back EXPECT the form not dirty`() = runTest(dispatcher) {
        // Prepare
        accounts.create(cardInput.copy(name = "Wallet"))
        val viewModel = existing(rule(accounts.create(cardInput)))
        val expected = false

        // Do
        viewModel.setKind(RuleKind.Transfer)
        viewModel.setKind(RuleKind.Expense)
        settle()
        val actual = viewModel.ready().dirty

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the kind went to a transfer and back EXPECT the money of the family not counted as changed here`() = runTest(dispatcher) {
        // Prepare
        val dollars = accounts.create(cardInput.copy(name = "Dollars", currency = CurrencyCode("USD")))
        val (id, viewModel) = openedThenChanged {
            it.copy(details = (it.details as OperationDetails.Expense).copy(accountId = dollars, amountMinor = 3_000))
        }
        val expected = stored(id).details to "Mine"

        // Do
        viewModel.setKind(RuleKind.Transfer)
        viewModel.setKind(RuleKind.Expense)
        viewModel.setComment("Mine")
        submitted(viewModel)
        val actual = stored(id).details to stored(id).comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the amount after my edit EXPECT undo to keep theirs`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val viewModel = existing(id)
        viewModel.setAmountText(AmountSlot.From, "500")
        submitted(viewModel)
        rules.update(id, stored(id).amount(900_000))
        val expected = 900_000L

        // Do
        undo()
        val actual = amountOf(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the schedule after my edit EXPECT undo to keep theirs`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val viewModel = existing(id)
        viewModel.setStepText("2")
        submitted(viewModel)
        rules.update(id, stored(id).copy(rule = monthly.copy(step = 3)))
        val expected = monthly.copy(step = 3)

        // Do
        undo()
        val actual = stored(id).rule

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the typed amount passes through the old one EXPECT the family's amount not put under the fingers`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val viewModel = following(id)
        viewModel.setAmountText(AmountSlot.From, "1500")
        rules.update(id, stored(id).amount(200_000))
        settle()
        val expected = "12000"

        // Do
        viewModel.setAmountText(AmountSlot.From, "12000")
        settle()
        val actual = viewModel.ready().text(RuleField.Amount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the typed comment passes through the old one EXPECT the family's comment not put under the fingers`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val viewModel = following(id)
        viewModel.setComment("x")
        rules.update(id, stored(id).copy(comment = "Theirs"))
        settle()
        val expected = ""

        // Do
        viewModel.setComment("")
        settle()
        val actual = viewModel.ready().form.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed text is saved EXPECT the form to follow again`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val viewModel = following(id)
        viewModel.setComment("Mine")
        submitted(viewModel)
        val expected = "Theirs"

        // Do
        rules.update(id, stored(id).copy(comment = "Theirs"))
        settle()
        val actual = viewModel.ready().form.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one sum of a currency transfer changed here and the other by the family EXPECT both from here`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val dollars = accounts.create(cardInput.copy(name = "Dollars", currency = CurrencyCode("USD")))
        val details = OperationDetails.Transfer(card, 4_000_000, dollars, 10_000, null)
        val id = rules.create(RecurringOperationInput(details, null, monthly))
        val viewModel = existing(id)
        rules.update(id, stored(id).copy(details = details.copy(toAmountMinor = 11_000)))
        settle()
        val expected: OperationDetails = details.copy(fromAmountMinor = 5_000_000)

        // Do
        viewModel.setAmountText(AmountSlot.From, "50000")
        submitted(viewModel)
        val actual = stored(id).details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the ending switched to a date here EXPECT the shown date written over the family's one`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val viewModel = existing(id)
        rules.update(id, stored(id).copy(rule = monthly.copy(endDate = LocalDate(2028, 1, 1))))
        settle()
        viewModel.setEnding(RuleEnding.Date)
        settle()
        val expected = viewModel.ready().form.endDate

        // Do
        submitted(viewModel)
        val actual = stored(id).rule.endDate

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the unit switched here EXPECT the shown step written over the family's one`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val viewModel = existing(id)
        rules.update(id, stored(id).copy(rule = monthly.copy(step = 3)))
        settle()
        val expected = PeriodUnit.WEEK to 1

        // Do
        viewModel.setInterval(PeriodUnit.WEEK)
        submitted(viewModel)
        val actual = stored(id).rule.unit to stored(id).rule.step

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family added the typed payee before the save EXPECT the rule with it`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val viewModel = existing(id)
        viewModel.setPayeeText("Shop")
        val shop = payees.create("Shop")
        settle()
        val expected = Triple(true, shop, listOf(shop))

        // Do
        val dirty = viewModel.ready().dirty
        submitted(viewModel)
        val actual = Triple(dirty, (stored(id).details as OperationDetails.Expense).payeeId, payees.observePayees().first().map { it.id })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the card closed during the deletion EXPECT the deletion still taken back`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput))
        val viewModel = existing(id)
        val expected = emptyList<RecurringOperationId>() to listOf(id)

        // Do
        viewModel.remove {}
        viewModel.viewModelScope.cancel()
        settle()
        val deleted = storedRules().map { it.id }
        undo()
        val actual = deleted to storedRules().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    /** What waits by today: the dates and the amounts. */
    private suspend fun waiting(): List<Pair<LocalDate, Long>> =
        RecurringPlan.expected(storedRules(), rules.observeHandled().first(), today).map { it.date to (it.rule.details as OperationDetails.Expense).amountMinor }

    @Test
    fun `WHEN the phone changes the schedule and the amount EXPECT the waiting payment as it was and the new ones from tomorrow`() = runTest(dispatcher) {
        // Prepare
        val rent = RecurrenceRule(LocalDate(2026, 11, 28), null, PeriodUnit.MONTH, 1)
        val id = rule(accounts.create(cardInput), rent)
        val viewModel = formViewModel(RecurringFormRoute(recurringId = id.value.toString()))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Triple(listOf(LocalDate(2026, 11, 28) to 1_200_000L), LocalDate(2026, 12, 2), 500L)

        // Do
        viewModel.setMonthDay(5)
        viewModel.clearAmount()
        viewModel.onKey(KeypadKey.Digit(5))
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = Triple(waiting(), stored(id).trackFrom, amountOf(id))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the schedule of a rule posted before changes EXPECT only the payments not posted kept`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rule(card, RecurrenceRule(LocalDate(2026, 10, 28), null, PeriodUnit.MONTH, 1))
        rules.post(id, LocalDate(2026, 10, 28), OperationInput(LocalDate(2026, 10, 28), OperationDetails.Expense(card, 1_200_000, null, null), null, emptySet()))
        val viewModel = existing(id)
        val expected = listOf(LocalDate(2026, 11, 28) to 1_200_000L)

        // Do
        viewModel.setMonthDay(5)
        submitted(viewModel)
        val actual = waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a change of the schedule is taken back EXPECT the rule alone and its payment waiting once`() = runTest(dispatcher) {
        // Prepare
        val rent = RecurrenceRule(LocalDate(2026, 11, 28), null, PeriodUnit.MONTH, 1)
        val id = rule(accounts.create(cardInput), rent)
        val before = storedRules()
        val viewModel = existing(id)
        viewModel.setMonthDay(5)
        submitted(viewModel)
        val expected = before.map { it.id to it.toInput() } to listOf(LocalDate(2026, 11, 28) to 1_200_000L)

        // Do
        undo()
        val actual = storedRules().map { it.id to it.toInput() } to waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the kept payment was posted before the change is taken back EXPECT it not awaited again`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rule(card, RecurrenceRule(LocalDate(2026, 11, 28), null, PeriodUnit.MONTH, 1))
        val viewModel = existing(id)
        viewModel.setMonthDay(5)
        submitted(viewModel)
        val date = LocalDate(2026, 11, 28)
        rules.post(ScheduleChange.keptId(id, date), date, OperationInput(date, OperationDetails.Expense(card, 1_200_000, null, null), null, emptySet()))
        backgroundScope.launch { KeptPayments(rules, { day }).run() }
        advanceUntilIdle()
        val expected = emptyList<Pair<LocalDate, Long>>()

        // Do
        undo()
        val actual = waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount of the kept payment was changed before the change is taken back EXPECT it waiting once with that amount`() = runTest(dispatcher) {
        // Prepare
        val rent = RecurrenceRule(LocalDate(2026, 11, 28), null, PeriodUnit.MONTH, 1)
        val id = rule(accounts.create(cardInput), rent)
        val viewModel = existing(id)
        viewModel.setMonthDay(5)
        submitted(viewModel)
        val kept = ScheduleChange.keptId(id, LocalDate(2026, 11, 28))
        rules.update(kept, stored(kept).amount(900_000))
        backgroundScope.launch { KeptPayments(rules, { day }).run() }
        advanceUntilIdle()
        val expected = listOf(LocalDate(2026, 11, 28) to 900_000L)

        // Do
        undo()
        val actual = waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the amount of a rule changes EXPECT its waiting payment with the new amount`() = runTest(dispatcher) {
        // Prepare
        val rent = RecurrenceRule(LocalDate(2026, 11, 28), null, PeriodUnit.MONTH, 1)
        val id = rule(accounts.create(cardInput), rent)
        val viewModel = existing(id)
        val expected = listOf(LocalDate(2026, 11, 28) to 50_000L)

        // Do
        viewModel.setAmountText(AmountSlot.From, "500")
        submitted(viewModel)
        val actual = waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a form opened before the family changed the schedule is saved EXPECT the payment waiting once`() = runTest(dispatcher) {
        // Prepare
        val rent = RecurrenceRule(LocalDate(2026, 11, 28), null, PeriodUnit.MONTH, 1)
        val id = rule(accounts.create(cardInput), rent)
        val viewModel = formViewModel(RecurringFormRoute(recurringId = id.value.toString()))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        rules.update(id, stored(id).copy(rule = rent.copy(monthDay = 5), trackFrom = LocalDate(2026, 12, 2)), keepWaiting = listOf(LocalDate(2026, 11, 28)))
        val expected = listOf(LocalDate(2026, 11, 28) to 1_200_000L)

        // Do
        viewModel.setComment("аренда")
        viewModel.save()
        advanceUntilIdle()
        val actual = waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the posting of a kept payment is deleted after the change was taken back EXPECT it waiting again`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rule(card, RecurrenceRule(LocalDate(2026, 11, 28), null, PeriodUnit.MONTH, 1))
        val viewModel = existing(id)
        viewModel.setMonthDay(5)
        submitted(viewModel)
        val date = LocalDate(2026, 11, 28)
        val posted = rules.post(ScheduleChange.keptId(id, date), date, OperationInput(date, OperationDetails.Expense(card, 1_200_000, null, null), null, emptySet()))
        undo()
        backgroundScope.launch { KeptPayments(rules, { day }).run() }
        advanceUntilIdle()
        val expected = listOf(LocalDate(2026, 11, 28) to 1_200_000L)

        // Do
        operations.delete(posted)
        advanceUntilIdle()
        val actual = waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the start of a rule that has not begun moves to today EXPECT the payment of today shown and waiting`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput), monthly)
        val viewModel = existing(id)
        val expected = today to listOf(today to 1_200_000L)

        // Do
        viewModel.setStartDate(today)
        settle()
        val shown = viewModel.ready().datesFrom
        submitted(viewModel)
        val actual = shown to waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the new schedule of a begun rule is saved EXPECT the nearest dates still from tomorrow`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput), RecurrenceRule(LocalDate(2026, 11, 28), null, PeriodUnit.MONTH, 1))
        val viewModel = existing(id)
        val tomorrow = LocalDate(2026, 12, 2)
        val expected = tomorrow to tomorrow

        // Do
        viewModel.setMonthDay(1)
        settle()
        val before = viewModel.ready().datesFrom
        submitted(viewModel)
        val actual = before to viewModel.ready().datesFrom

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payment was posted ahead and the start moves to today EXPECT nothing waiting today`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = rule(card, monthly)
        rules.post(id, monthly.startDate, OperationInput(today, OperationDetails.Expense(card, 1_200_000, null, null), null, emptySet()))
        val viewModel = existing(id)
        val expected = emptyList<Pair<LocalDate, Long>>()

        // Do
        viewModel.setStartDate(today)
        submitted(viewModel)
        val actual = waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN what is typed is not to be saved EXPECT the form as it was opened`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput), monthly)
        val viewModel = existing(id)
        val expected = viewModel.ready()

        // Do
        viewModel.setComment("аренда")
        viewModel.setStepText("0")
        settle()
        viewModel.discard()
        settle()
        val actual = viewModel.ready()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a form is saved the day after it was opened EXPECT the payment of that day kept`() = runTest(dispatcher) {
        // Prepare
        val id = rule(accounts.create(cardInput), RecurrenceRule(LocalDate(2026, 12, 2), null, PeriodUnit.MONTH, 1))
        val viewModel = formViewModel(RecurringFormRoute(recurringId = id.value.toString()))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(LocalDate(2026, 12, 2))

        // Do
        viewModel.setMonthDay(5)
        day.value = LocalDate(2026, 12, 2)
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = RecurringPlan.expected(storedRules(), rules.observeHandled().first(), day.value).map { it.date }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the schedule changes in the form EXPECT the next dates named from tomorrow`() = runTest(dispatcher) {
        // Prepare
        val rent = RecurrenceRule(LocalDate(2026, 11, 28), null, PeriodUnit.MONTH, 1)
        val id = rule(accounts.create(cardInput), rent)
        val viewModel = formViewModel(RecurringFormRoute(recurringId = id.value.toString()))
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = today to LocalDate(2026, 12, 2)

        // Do
        val before = (viewModel.state.value as RecurringFormUiState.Ready).datesFrom
        viewModel.setMonthDay(5)
        advanceUntilIdle()
        val actual = before to (viewModel.state.value as RecurringFormUiState.Ready).datesFrom

        // Check
        assertEquals(expected, actual)
    }
}
