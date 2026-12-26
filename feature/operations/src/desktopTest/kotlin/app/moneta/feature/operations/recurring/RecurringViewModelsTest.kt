package app.moneta.feature.operations.recurring

import app.moneta.core.model.common.DefaultAccountPreference
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.operation.OperationInput
import app.moneta.feature.operations.picker.PayeePick
import app.moneta.core.model.money.FixedDecimal
import app.moneta.feature.operations.recurring.logic.RecurringFormState
import app.moneta.feature.operations.recurring.logic.RuleKind
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.koin.dsl.module

private val AMD = CurrencyCode("AMD")
private val today = LocalDate(2026, 12, 1)
private val cardInput = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, today, null)
private val monthly = RecurrenceRule(LocalDate(2026, 12, 10), null, PeriodUnit.MONTH, 1, monthDay = 10)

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
    private val fixedToday = module { single<TodaySource> { TodaySource { flowOf(today) } } }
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

    private fun formViewModel(route: RecurringFormRoute) =
        RecurringFormViewModel(route, rules, accounts, categories, payees, operations, application.koin.get(), defaultAccount)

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
}
