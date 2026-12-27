package app.moneta.feature.accounts.editor

import androidx.lifecycle.viewModelScope
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.account.PaymentSystem
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.feature.accounts.goals.AccountGoalsViewModel
import app.moneta.feature.accounts.goals.GoalWrite
import app.moneta.feature.accounts.logic.PayoffChoice
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.feature.accounts.AMD
import app.moneta.feature.accounts.EUR
import app.moneta.feature.accounts.logic.AccountForm
import app.moneta.feature.accounts.logic.PaymentChoice
import app.moneta.feature.accounts.logic.toInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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

private val fixedClock = object : Clock {
    override fun now(): Instant = Instant.parse("2026-11-30T12:00:00Z")
}
private val yerevanToday = LocalDate(2026, 11, 30)

private val cardForm = AccountForm(
    name = "Карта Ameria",
    type = AccountType.CARD,
    currency = "AMD",
    startBalance = "412850",
    startDate = yerevanToday,
    inBudget = true,
    archived = false,
    loanTerms = null,
)

private val fullCard = cardForm.copy(
    rateBank = Bank.ARDSHINBANK,
    paymentChoice = PaymentChoice.Visa,
    countInSavings = false,
    goalOn = true,
    goalAmount = "50000",
)

@OptIn(ExperimentalCoroutinesApi::class)
class AccountEditorViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@AccountEditorViewModelTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val accounts = application.koin.get<AccountRepository>()
    private val settings = application.koin.get<SettingsRepository>()
    private val goals = application.koin.get<SavingsGoalRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private fun viewModel() = AccountEditorViewModel(accounts, settings, goals, { flowOf(yerevanToday) })

    private val failing = mutableSetOf<String>()
    private var afterCreate: () -> Unit = {}
    private val flaky = object : AccountRepository by accounts {
        override suspend fun create(input: AccountInput, externalRef: ExternalRef?): AccountId =
            accounts.create(input, externalRef).also { afterCreate() }

        override suspend fun updateRateSettings(id: AccountId, rateBank: Bank?, paymentSystem: PaymentSystem?) {
            check("rate" !in failing)
            accounts.updateRateSettings(id, rateBank, paymentSystem)
        }

        override suspend fun updateCountInSavings(id: AccountId, countInSavings: Boolean) {
            check("savings" !in failing)
            accounts.updateCountInSavings(id, countInSavings)
        }

        override suspend fun updatePlanning(id: AccountId, goal: AccountGoal?, loanPlan: LoanPlan?) {
            check("planning" !in failing)
            accounts.updatePlanning(id, goal, loanPlan)
        }

        override suspend fun delete(id: AccountId) {
            check("delete" !in failing)
            accounts.delete(id)
        }
    }
    private fun flakyViewModel() = AccountEditorViewModel(flaky, settings, goals, { flowOf(yerevanToday) })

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
    fun `WHEN main currency is not chosen EXPECT blank card form in AMD with budget flag by type`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = AccountEditorUiState.Ready(
            AccountForm(
                name = "",
                type = AccountType.CARD,
                currency = "AMD",
                startBalance = "",
                startDate = yerevanToday,
                inBudget = null,
                archived = false,
                loanTerms = null,
            ),
            yerevanToday,
        )

        // Do
        advanceUntilIdle()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN main currency is chosen EXPECT blank form in that currency`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        settings.setMainCurrency(EUR)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = "EUR"

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountEditorUiState.Ready).initial.currency

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN valid form saved EXPECT account created with the form input`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        val expected = AccountInput("Карта Ameria", AccountType.CARD, AMD, true, false, 41_285_000, yerevanToday, null)

        // Do
        viewModel.save(cardForm)
        advanceUntilIdle()
        val actual = accounts.observeAccounts().first().single().toInput()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN card with bank and payment system saved EXPECT rate settings stored`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        val expected = Pair<Bank?, PaymentSystem?>(Bank.ARDSHINBANK, PaymentSystem.VISA)

        // Do
        viewModel.save(cardForm.copy(rateBank = Bank.ARDSHINBANK, paymentChoice = PaymentChoice.Visa))
        advanceUntilIdle()
        val account = accounts.observeAccounts().first().single()
        val actual = Pair(account.rateBank, account.paymentSystem)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan outside budget saved untouched EXPECT savings off`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        val expected = false

        // Do
        viewModel.save(cardForm.copy(type = AccountType.LOAN, inBudget = false))
        advanceUntilIdle()
        val actual = accounts.observeAccounts().first().single().countInSavings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN card outside budget saved with savings switched off EXPECT savings off`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        val expected = false

        // Do
        viewModel.save(cardForm.copy(inBudget = false, countInSavings = false))
        advanceUntilIdle()
        val actual = accounts.observeAccounts().first().single().countInSavings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan outside budget saved with savings switched on EXPECT savings on`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        val expected = true

        // Do
        viewModel.save(cardForm.copy(type = AccountType.LOAN, inBudget = false, countInSavings = true))
        advanceUntilIdle()
        val actual = accounts.observeAccounts().first().single().countInSavings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN valid form saved EXPECT save answered with id of created account`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()

        // Do
        viewModel.save(cardForm)
        val actual = viewModel.saveResults.first()
        val expected = SaveResult.Saved(accounts.observeAccounts().first().single().id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN name is empty EXPECT message and nothing created`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        val expected = "Введите название счёта"

        // Do
        viewModel.save(cardForm.copy(name = ""))
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN name is empty EXPECT save answered with the name field`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        val expected = SaveResult.Failed("name")

        // Do
        viewModel.save(cardForm.copy(name = ""))
        val actual = viewModel.saveResults.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN save is repeated EXPECT every call answered`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        val results = mutableListOf<SaveResult>()
        backgroundScope.launch { viewModel.saveResults.collect { results += it } }

        // Do
        viewModel.save(cardForm)
        viewModel.save(cardForm)
        advanceUntilIdle()
        runCurrent()
        val expected = listOf(SaveResult.Failed(), SaveResult.Saved(accounts.observeAccounts().first().single().id))
        val actual = results.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account created EXPECT draft dropped`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        val blank = cardForm.copy(name = "")
        viewModel.draft.edit(cardForm, blank)
        val expected = blank

        // Do
        viewModel.save(cardForm)
        advanceUntilIdle()
        val actual = viewModel.draft.value(blank)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN save is repeated EXPECT one account created`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        val expected = 1

        // Do
        viewModel.save(cardForm)
        viewModel.save(cardForm)
        advanceUntilIdle()
        val actual = accounts.observeAccounts().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the write fails not with a domain error EXPECT every save answered`() = runTest(dispatcher) {
        // Prepare
        val broken = object : AccountRepository by accounts {
            override suspend fun create(input: AccountInput, externalRef: ExternalRef?) = error("broken storage")
        }
        val viewModel = AccountEditorViewModel(broken, settings, goals, { flowOf(yerevanToday) })
        val results = mutableListOf<SaveResult>()
        backgroundScope.launch { viewModel.saveResults.collect { results += it } }
        val expected = listOf<SaveResult>(SaveResult.Failed(), SaveResult.Failed())

        // Do
        viewModel.save(cardForm)
        advanceUntilIdle()
        viewModel.save(cardForm)
        advanceUntilIdle()
        runCurrent()
        val actual = results.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN bank write fails and save is repeated EXPECT one account with every setting`() = runTest(dispatcher) {
        // Prepare
        val viewModel = flakyViewModel()
        val expected = listOf(listOf(Bank.ARDSHINBANK, PaymentSystem.VISA, false, AccountGoal(5_000_000, null)))
        failing += "rate"
        viewModel.save(fullCard)
        advanceUntilIdle()
        failing.clear()

        // Do
        viewModel.save(fullCard)
        advanceUntilIdle()
        val actual = accounts.observeAccounts().first().map { listOf(it.rateBank, it.paymentSystem, it.countInSavings, it.goal) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN savings write fails and save is repeated EXPECT one account with every setting`() = runTest(dispatcher) {
        // Prepare
        val viewModel = flakyViewModel()
        val expected = listOf(listOf(Bank.ARDSHINBANK, PaymentSystem.VISA, false, AccountGoal(5_000_000, null)))
        failing += "savings"
        viewModel.save(fullCard)
        advanceUntilIdle()
        failing.clear()

        // Do
        viewModel.save(fullCard)
        advanceUntilIdle()
        val actual = accounts.observeAccounts().first().map { listOf(it.rateBank, it.paymentSystem, it.countInSavings, it.goal) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN planning write fails and save is repeated EXPECT one account with every setting`() = runTest(dispatcher) {
        // Prepare
        val viewModel = flakyViewModel()
        val expected = listOf(listOf(Bank.ARDSHINBANK, PaymentSystem.VISA, false, AccountGoal(5_000_000, null)))
        failing += "planning"
        viewModel.save(fullCard)
        advanceUntilIdle()
        failing.clear()

        // Do
        viewModel.save(fullCard)
        advanceUntilIdle()
        val actual = accounts.observeAccounts().first().map { listOf(it.rateBank, it.paymentSystem, it.countInSavings, it.goal) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN type and currency change after a failed save EXPECT one account as in the form now`() = runTest(dispatcher) {
        // Prepare
        val viewModel = flakyViewModel()
        val expected = listOf(AccountInput("Карта Ameria", AccountType.CASH, EUR, true, false, 41_285_000, yerevanToday, null))
        failing += "rate"
        viewModel.save(fullCard)
        advanceUntilIdle()
        failing.clear()

        // Do
        viewModel.save(cardForm.copy(type = AccountType.CASH, currency = "EUR"))
        advanceUntilIdle()
        val actual = accounts.observeAccounts().first().map { it.toInput() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the half created account cannot be deleted EXPECT message to save again`() = runTest(dispatcher) {
        // Prepare
        val viewModel = flakyViewModel()
        val expected = "Счёт создан, но сохранилось не всё. Нажмите «Сохранить» ещё раз"
        failing += listOf("rate", "delete")

        // Do
        viewModel.save(fullCard)
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN delete failed too and save is repeated EXPECT the same account completed with the new form`() = runTest(dispatcher) {
        // Prepare
        val viewModel = flakyViewModel()
        failing += listOf("rate", "delete")
        viewModel.save(fullCard)
        advanceUntilIdle()
        val id = accounts.observeAccounts().first().single().id
        failing.clear()
        // A loan is not in savings by default, the card created before was: the flag must be written all the same.
        val expected = listOf(listOf(id, AccountType.LOAN, "EUR", false, null, null, null))

        // Do
        viewModel.save(cardForm.copy(type = AccountType.LOAN, currency = "EUR"))
        advanceUntilIdle()
        val actual = accounts.observeAccounts().first()
            .map { listOf(it.id, it.type, it.currency.value, it.countInSavings, it.rateBank, it.paymentSystem, it.goal) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the half created account is deleted between attempts EXPECT a new one with every setting`() = runTest(dispatcher) {
        // Prepare
        val viewModel = flakyViewModel()
        val expected = listOf(listOf(Bank.ARDSHINBANK, PaymentSystem.VISA, false, AccountGoal(5_000_000, null)))
        failing += listOf("planning", "delete")
        viewModel.save(fullCard)
        advanceUntilIdle()
        failing.clear()
        accounts.delete(accounts.observeAccounts().first().single().id)

        // Do
        viewModel.save(fullCard)
        advanceUntilIdle()
        val actual = accounts.observeAccounts().first().map { listOf(it.rateBank, it.paymentSystem, it.countInSavings, it.goal) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form is left in the middle of the writes EXPECT the account written whole`() = runTest(dispatcher) {
        // Prepare
        val viewModel = flakyViewModel()
        val expected = listOf(listOf(Bank.ARDSHINBANK, PaymentSystem.VISA, false, AccountGoal(5_000_000, null)))
        afterCreate = { viewModel.viewModelScope.cancel() }

        // Do
        viewModel.save(fullCard)
        advanceUntilIdle()
        val actual = accounts.observeAccounts().first().map { listOf(it.rateBank, it.paymentSystem, it.countInSavings, it.goal) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account added from the card and taken back EXPECT no account`() = runTest(dispatcher) {
        // Prepare
        val undo = UndoHistory()
        val viewModel = AccountEditorViewModel(accounts, settings, goals, { flowOf(yerevanToday) }, undo)
        viewModel.saveInCard(fullCard)
        advanceUntilIdle()
        val expected = emptyList<Account>()

        // Do
        undo.undoLast()
        val actual = accounts.observeAccounts().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family renamed the new account EXPECT undo refused and the account kept`() = runTest(dispatcher) {
        // Prepare
        val undo = UndoHistory()
        val viewModel = AccountEditorViewModel(accounts, settings, goals, { flowOf(yerevanToday) }, undo)
        viewModel.saveInCard(cardForm)
        advanceUntilIdle()
        val account = accounts.observeAccounts().first().single()
        accounts.update(account.id, account.toInput().copy(name = "Семейная"))
        val expected = listOf("Семейная") to "Не вернуть: счёт с тех пор изменили"

        // Do
        undo.undoLast()
        val actual = accounts.observeAccounts().first().map { it.name } to undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the date typed is not a date EXPECT nothing created and the field named`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        viewModel.draft.typeDate("startDate", "31.02", cardForm.startDate, false)
        val expected = SaveResult.Failed("startDate") to emptyList<Account>()

        // Do
        viewModel.saveInCard(cardForm)
        advanceUntilIdle()
        val actual = viewModel.saveResults.first() to accounts.observeAccounts().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only a payment is typed for a loan EXPECT nothing created`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        val expected = SaveResult.Failed("loanAmount") to emptyList<Account>()

        // Do
        viewModel.saveInCard(cardForm.copy(type = AccountType.LOAN, manualPayment = "64300"))
        advanceUntilIdle()
        val actual = viewModel.saveResults.first() to accounts.observeAccounts().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new deposit with goals is taken back step by step EXPECT the account and the goal kept`() = runTest(dispatcher) {
        // Prepare
        val undo = UndoHistory()
        val viewModel = AccountEditorViewModel(accounts, settings, goals, { flowOf(yerevanToday) }, undo)
        viewModel.saveInCard(cardForm.copy(type = AccountType.DEPOSIT, inBudget = false))
        advanceUntilIdle()
        val id = accounts.observeAccounts().first().single().id
        val cards = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(yerevanToday) }, undo)
        cards.submit(GoalWrite.Create(SavingsGoalInput("Отпуск", 1_000_000, null)))
        advanceUntilIdle()
        // A view model of a card writes once, the next card has its own.
        val split = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(yerevanToday) }, undo)
        val goal = goals.observeGoals().first().single().id
        split.submit(GoalWrite.Move("Разложено по целям", mapOf(goal to 500_000L)) { null })
        advanceUntilIdle()
        val expected = listOf("Карта Ameria") to listOf("Отпуск")

        // Do
        repeat(3) { undo.undoLast() }
        val actual = accounts.observeAccounts().first().map { it.name } to goals.observeGoals().first().map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a deposit with a term and no rate is saved from the card EXPECT the rate named and nothing created`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        val expected = SaveResult.Failed("rate") to emptyList<Account>()

        // Do
        viewModel.saveInCard(cardForm.copy(type = AccountType.DEPOSIT, depositEnd = LocalDate(2027, 11, 30)))
        advanceUntilIdle()
        val actual = viewModel.saveResults.first() to accounts.observeAccounts().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a deposit paid quarterly has no rate EXPECT the save from the card refused`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        val expected = SaveResult.Failed("rate")

        // Do
        viewModel.saveInCard(cardForm.copy(type = AccountType.DEPOSIT, payoff = PayoffChoice.Quarterly))
        val actual = viewModel.saveResults.first()

        // Check
        assertEquals(expected, actual)
    }
}
