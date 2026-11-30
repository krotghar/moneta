package app.moneytracker.feature.accounts.card

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.feature.accounts.AMD
import app.moneytracker.feature.accounts.logic.AccountForm
import app.moneytracker.feature.accounts.today
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Instant

private val fixedClock = object : Clock {
    override fun now(): Instant = Instant.parse("2026-11-30T12:00:00Z")
}

private val depositInput = AccountInput("Вклад", AccountType.DEPOSIT, AMD, true, false, 0, today, null)

@OptIn(ExperimentalCoroutinesApi::class)
class AccountCardViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@AccountCardViewModelTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MoneyTrackerDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val accounts = application.koin.get<AccountRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val categories = application.koin.get<CategoryRepository>()
    private val settings = application.koin.get<SettingsRepository>()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        application.close()
    }

    private fun viewModel(id: AccountId) = AccountCardViewModel(id, accounts, operations, categories, settings, fixedClock)

    private fun expense(id: AccountId) = OperationInput(today, OperationDetails.Expense(id, 1_000, null, null), null, emptySet())

    @Test
    fun `WHEN account has no operations and flag requested EXPECT flag changed at once`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val viewModel = viewModel(id)
        val expected = false

        // Do
        viewModel.requestBudgetFlag(false)
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.inBudget

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has operations and flag requested EXPECT confirmation pending`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected: Boolean? = false

        // Do
        viewModel.requestBudgetFlag(false)
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).confirmBudgetChange

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has operations and flag requested EXPECT flag unchanged until confirmed`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        val expected = true

        // Do
        viewModel.requestBudgetFlag(false)
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.inBudget

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget change dismissed EXPECT flag unchanged`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        viewModel.requestBudgetFlag(false)
        advanceUntilIdle()
        val expected = true

        // Do
        viewModel.dismissBudgetChange()
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.inBudget

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget change dismissed EXPECT no confirmation pending`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        viewModel.requestBudgetFlag(false)
        advanceUntilIdle()

        // Do
        viewModel.dismissBudgetChange()
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).confirmBudgetChange

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN budget change confirmed EXPECT flag changed`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        viewModel.requestBudgetFlag(false)
        advanceUntilIdle()
        val expected = false

        // Do
        viewModel.confirmBudgetChange()
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.inBudget

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency changed on account with operations EXPECT currency message`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        val form = AccountForm.of(accounts.observeAccount(id).first()!!).copy(currency = "USD")
        val expected = "Валюту нельзя сменить: у счёта есть операции. Заведите новый счёт в нужной валюте."

        // Do
        viewModel.save(form)
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account with operations deleted EXPECT delete message`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        val expected = "Счёт нельзя удалить: на него ссылаются операции. Его можно скрыть."

        // Do
        viewModel.delete()
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more than five operations EXPECT five recent ones`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        repeat(6) { operations.create(expense(id)) }
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = 5

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).operations.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN show all requested EXPECT every operation`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        repeat(6) { operations.create(expense(id)) }
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = 6

        // Do
        viewModel.showAll()
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).operations.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account with operations edited with other budget flag in form EXPECT flag unchanged`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        val form = AccountForm.of(accounts.observeAccount(id).first()!!).copy(name = "Вклад 2", inBudget = false)
        val expected = true

        // Do
        viewModel.save(form)
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.inBudget

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited account saved EXPECT name changed`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val viewModel = viewModel(id)
        val form = AccountForm.of(accounts.observeAccount(id).first()!!).copy(name = "Вклад 2")
        val expected = "Вклад 2"

        // Do
        viewModel.save(form)
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.name

        // Check
        assertEquals(expected, actual)
    }
}
