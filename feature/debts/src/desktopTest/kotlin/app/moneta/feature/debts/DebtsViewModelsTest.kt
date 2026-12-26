package app.moneta.feature.debts

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.debts.list.DebtsUiState
import app.moneta.feature.debts.list.DebtsViewModel
import app.moneta.feature.debts.person.DebtPersonUiState
import app.moneta.feature.debts.person.DebtPersonViewModel
import app.moneta.feature.debts.person.HAS_OPERATIONS_MESSAGE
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
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val today = LocalDate(2026, 12, 2)
private val cardInput = AccountInput("Карта", AccountType.CARD, AMD, true, false, 0, today, null)

@OptIn(ExperimentalCoroutinesApi::class)
class DebtsViewModelsTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@DebtsViewModelsTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform), ratesModule) }
    private val accounts = application.koin.get<AccountRepository>()
    private val payees = application.koin.get<PayeeRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val settings = application.koin.get<SettingsRepository>()

    private fun debtsViewModel() = DebtsViewModel(operations, payees, accounts, settings, { flowOf(today) }, application.koin.get<RateConverter>())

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
    fun `WHEN person created and debt given EXPECT row appears in the group of those who owe`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val account = accounts.create(cardInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(account, 80_000, DebtDirection.GIVEN, person), null, emptySet()))
        val viewModel = debtsViewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf("Арам")

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as DebtsUiState.Content).content.owedToMe.rows.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are no debt operations EXPECT the empty state`() = runTest(dispatcher) {
        // Prepare
        val viewModel = debtsViewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = false

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as DebtsUiState.Content).hasDebts

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN person with operations is deleted EXPECT message and the person stays`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(cardInput)
        val person = payees.create("Арам")
        operations.create(OperationInput(today, OperationDetails.Debt(account, 80_000, DebtDirection.GIVEN, person), null, emptySet()))
        val viewModel = DebtPersonViewModel(person, operations, payees, accounts, { flowOf(today) })
        backgroundScope.launch { viewModel.state.collect {} }
        val messages = mutableListOf<String>()
        backgroundScope.launch { viewModel.messages.collect { messages += it } }
        val expected = listOf(HAS_OPERATIONS_MESSAGE) to true

        // Do
        viewModel.delete()
        advanceUntilIdle()
        val actual = messages.toList() to (viewModel.state.value is DebtPersonUiState.Content)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN person without operations is deleted EXPECT the screen closed`() = runTest(dispatcher) {
        // Prepare
        val person = payees.create("Арам")
        val viewModel = DebtPersonViewModel(person, operations, payees, accounts, { flowOf(today) })
        backgroundScope.launch { viewModel.state.collect {} }
        val closed = mutableListOf<Unit>()
        backgroundScope.launch { viewModel.closed.collect { closed += it } }
        val expected = 1

        // Do
        viewModel.delete()
        advanceUntilIdle()
        val actual = closed.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN person is renamed EXPECT the card shows the new name`() = runTest(dispatcher) {
        // Prepare
        val person = payees.create("Арам")
        val viewModel = DebtPersonViewModel(person, operations, payees, accounts, { flowOf(today) })
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = "Арам Г."

        // Do
        viewModel.rename("  Арам Г. ")
        advanceUntilIdle()
        val actual = (viewModel.state.value as DebtPersonUiState.Content).person.name

        // Check
        assertEquals(expected, actual)
    }

    private fun cardViewModel(person: PayeeId, undo: UndoHistory) = DebtPersonViewModel(person, operations, payees, accounts, { flowOf(today) }, undo)

    private suspend fun names() = payees.observePayees().first().map { it.name }

    @Test
    fun `WHEN a rename in the card is undone EXPECT the old name`() = runTest(dispatcher) {
        // Prepare
        val person = payees.create("Арам")
        val undo = UndoHistory()
        cardViewModel(person, undo).rename("Арам Г.", undoable = true)
        advanceUntilIdle()
        val expected = listOf("Арам")

        // Do
        undo.undoLast()
        val actual = names()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the person is renamed again before the undo EXPECT the later name kept`() = runTest(dispatcher) {
        // Prepare
        val person = payees.create("Арам")
        val undo = UndoHistory()
        cardViewModel(person, undo).rename("Арам Г.", undoable = true)
        advanceUntilIdle()
        payees.rename(person, "Арам из офиса")
        val expected = listOf("Арам из офиса")

        // Do
        undo.undoLast()
        val actual = names()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dollar debt was returned in drams once EXPECT the button of the card still the return of the user`() = runTest(dispatcher) {
        // Prepare
        val drams = accounts.create(cardInput)
        val dollars = accounts.create(cardInput.copy(name = "Доллары", currency = CurrencyCode("USD")))
        val person = payees.create("Арам")
        // The older debt: it says whose the return is.
        operations.create(OperationInput(LocalDate(2026, 11, 1), OperationDetails.Debt(dollars, 10_000, DebtDirection.RECEIVED, person), null, emptySet()))
        operations.create(OperationInput(today, OperationDetails.Debt(drams, 4_000_000, DebtDirection.GIVEN, person), null, emptySet()))
        val viewModel = cardViewModel(person, UndoHistory())
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = "Вернул"

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as DebtPersonUiState.Content).person.returnLabel

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the old name is taken before the undo EXPECT no second person with it`() = runTest(dispatcher) {
        // Prepare
        val person = payees.create("Арам")
        val undo = UndoHistory()
        cardViewModel(person, undo).rename("Арам Г.", undoable = true)
        advanceUntilIdle()
        payees.create("Арам")
        val expected = listOf("Арам", "Арам Г.")

        // Do
        undo.undoLast()
        val actual = names().sorted()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a deletion in the card is undone EXPECT the person with the same name`() = runTest(dispatcher) {
        // Prepare
        val person = payees.create("Арам")
        val undo = UndoHistory()
        cardViewModel(person, undo).delete(undoable = true)
        advanceUntilIdle()
        val expected = emptyList<String>() to listOf("Арам")

        // Do
        val deleted = names()
        undo.undoLast()
        val actual = deleted to names()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a phone renames a person EXPECT no undo step`() = runTest(dispatcher) {
        // Prepare
        val person = payees.create("Арам")
        val undo = UndoHistory()
        cardViewModel(person, undo).rename("Арам Г.")
        advanceUntilIdle()
        val expected = null

        // Do
        val actual = undo.notice.value

        // Check
        assertEquals(expected, actual)
    }
}
