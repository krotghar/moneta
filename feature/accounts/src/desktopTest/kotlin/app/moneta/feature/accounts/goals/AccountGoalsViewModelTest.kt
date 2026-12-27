package app.moneta.feature.accounts.goals

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.undo.UndoHistory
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

    @Test
    fun `WHEN the same move is submitted twice EXPECT it written once`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(savingsInput)
        val tripId = goals.create(id, tripInput)
        val viewModel = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(today) })
        val write = GoalWrite.Move("Разложено по целям", mapOf(tripId to 50_000_000L)) { null }
        val results = mutableListOf<Boolean>()
        backgroundScope.launch { viewModel.results.collect { results += it } }
        val expected = listOf(false, true) to listOf<Long?>(50_000_000)

        // Do
        viewModel.submit(write)
        viewModel.submit(write)
        advanceUntilIdle()
        val actual = results.toList() to goals.observeMoves().first().map { it.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN move taken back EXPECT the opposite move of the same date`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(savingsInput)
        val tripId = goals.create(id, tripInput)
        val undo = UndoHistory()
        val viewModel = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(today) }, undo)
        viewModel.submit(GoalWrite.Move("Разложено по целям", mapOf(tripId to 50_000_000L)) { null })
        advanceUntilIdle()
        val expected = setOf(50_000_000L to today, -50_000_000L to today)

        // Do
        undo.undoLast()
        val actual = goals.observeMoves().first().map { it.amountMinor!! to it.date }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the money has left the goal EXPECT move not taken back`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(savingsInput)
        val tripId = goals.create(id, tripInput)
        val undo = UndoHistory()
        val viewModel = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(today) }, undo)
        viewModel.submit(GoalWrite.Move("Разложено по целям", mapOf(tripId to 50_000_000L)) { null })
        advanceUntilIdle()
        goals.move(today, mapOf(tripId to -30_000_000L))
        val expected = listOf<Long?>(50_000_000, -30_000_000) to "Не вернуть: деньги цели с тех пор изменились"

        // Do
        undo.undoLast()
        val actual = goals.observeMoves().first().map { it.amountMinor }.sortedByDescending { it } to undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amounts no longer fit the goals EXPECT nothing moved`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(savingsInput)
        val tripId = goals.create(id, tripInput)
        val viewModel = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(today) })
        goals.move(today, mapOf(tripId to 200_000_000L))
        val typed = mapOf<SavingsGoalId?, Long>(tripId to 1_000L)
        val expected = 1

        // Do
        viewModel.submit(
            GoalWrite.Move("Разложено по целям", mapOf(tripId to 1_000L)) { GoalSplit.error(it, null, typed, AMD) },
        )
        advanceUntilIdle()
        val actual = goals.observeMoves().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the edited goal EXPECT edit not taken back`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(savingsInput)
        val tripId = goals.create(id, tripInput)
        val undo = UndoHistory()
        val viewModel = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(today) }, undo)
        viewModel.submit(GoalWrite.Update(tripId, tripInput.copy(name = "Море")))
        advanceUntilIdle()
        goals.update(tripId, tripInput.copy(name = "Горы"))
        val expected = listOf("Горы")

        // Do
        undo.undoLast()
        val actual = goals.observeGoals().first().map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted goal taken back EXPECT it with the same fields`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(savingsInput)
        val tripId = goals.create(id, tripInput)
        val undo = UndoHistory()
        val viewModel = AccountGoalsViewModel(id, accounts, operations, goals, { flowOf(today) }, undo)
        viewModel.submit(GoalWrite.Delete(tripId))
        advanceUntilIdle()
        val expected = listOf(tripInput)

        // Do
        undo.undoLast()
        val actual = goals.observeGoals().first().map { it.input() }

        // Check
        assertEquals(expected, actual)
    }
}
