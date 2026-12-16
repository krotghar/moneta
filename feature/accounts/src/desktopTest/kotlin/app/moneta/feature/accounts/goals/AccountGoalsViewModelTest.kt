package app.moneta.feature.accounts.goals

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.money.Money
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.feature.accounts.AMD
import app.moneta.feature.accounts.logic.plainAmount
import app.moneta.feature.accounts.today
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
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val savingsInput = AccountInput("Накопительный", AccountType.DEPOSIT, AMD, false, false, 200_000_000, today, null)
private val cardInput = AccountInput("Карта", AccountType.CARD, AMD, true, false, 50_000_000, today, null)
private val tripInput = SavingsGoalInput("Отпуск", 150_000_000, null)

@OptIn(ExperimentalCoroutinesApi::class)
class AccountGoalsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@AccountGoalsViewModelTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val accounts = application.koin.get<AccountRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val goals = application.koin.get<SavingsGoalRepository>()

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
    fun `WHEN account in the budget has no goals EXPECT no goals block`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(cardInput)
        val viewModel = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(today) })
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = null

        // Do
        advanceUntilIdle()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal created and money laid out EXPECT goal line and the rest unassigned`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(savingsInput)
        val viewModel = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(today) })
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf(
            "${plainAmount(50_000_000, AMD)} из ${plainAmount(150_000_000, AMD)} · без срока",
            "Не разложено · ${formatAmount(Money(150_000_000, AMD), AmountSign.Auto)}",
        )

        // Do
        viewModel.create(tripInput)
        advanceUntilIdle()
        val tripId = goals.observeGoals().first().single().id
        viewModel.move(mapOf(tripId to 50_000_000L))
        advanceUntilIdle()
        val block = viewModel.state.value!!.block
        val actual = listOf(block.open.single().line, block.unassigned)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN empty goal closed EXPECT it among the closed ones`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(savingsInput)
        val tripId = goals.create(id, tripInput)
        val viewModel = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(today) })
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = emptyList<String>() to listOf("Отпуск")

        // Do
        viewModel.setClosed(tripId, true)
        advanceUntilIdle()
        val block = viewModel.state.value!!.block
        val actual = block.open.map { it.name } to block.closed.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN form sheet opened for a goal EXPECT form filled from the goal`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(savingsInput)
        val tripId = goals.create(id, tripInput)
        val viewModel = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(today) })
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = GoalForm.of(goals.observeGoals().first().single(), AMD)

        // Do
        viewModel.openSheet(GoalsSheet.Form(tripId))
        val actual = viewModel.sheetInput.form.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sheet closed EXPECT typed amounts dropped`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(savingsInput)
        val viewModel = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(today) })
        viewModel.openSheet(GoalsSheet.Split(null))
        viewModel.sheetInput.splitTexts[null] = "1000"
        val expected = emptyMap<SavingsGoalId?, String>()

        // Do
        viewModel.openSheet(null)
        val actual = viewModel.sheetInput.splitTexts.toMap()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another sheet opened EXPECT typed amounts of the previous one dropped`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(savingsInput)
        val viewModel = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(today) })
        viewModel.openSheet(GoalsSheet.Split(null))
        viewModel.sheetInput.splitTexts[null] = "1000"
        val expected = GoalsSheet.TakeBack to emptyMap<SavingsGoalId?, String>()

        // Do
        viewModel.openSheet(GoalsSheet.TakeBack)
        val actual = viewModel.sheetInput.sheet to viewModel.sheetInput.splitTexts.toMap()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal of the open sheet is deleted EXPECT sheet closed`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(savingsInput)
        val tripId = goals.create(id, tripInput)
        val viewModel = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(today) })
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.openSheet(GoalsSheet.Goal(tripId))
        val expected = null

        // Do
        goals.delete(tripId)
        advanceUntilIdle()
        val actual = viewModel.sheetInput.sheet

        // Check
        assertEquals(expected, actual)
    }
}
