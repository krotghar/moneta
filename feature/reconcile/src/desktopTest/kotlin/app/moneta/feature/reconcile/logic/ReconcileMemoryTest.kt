package app.moneta.feature.reconcile.logic

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ReconcileMemoryTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@ReconcileMemoryTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val accounts = application.koin.get<AccountRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val memory = ReconcileMemory()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        application.close()
    }

    private suspend fun card(name: String = "Карта") = accounts.create(
        AccountInput(name, AccountType.CARD, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null),
    )

    private fun viewModel(card: AccountId?, wide: Boolean) = ReconcileViewModel(
        card,
        operations,
        accounts,
        application.koin.get<CategoryRepository>(),
        application.koin.get<PayeeRepository>(),
        { flowOf(LocalDate(2026, 12, 1)) },
        application.koin.get<RecurringOperationRepository>(),
        dispatcher,
        memory.sessionOf(card, wide),
    )

    /** A wide screen with the statement compared and one row ignored, kept as the screen keeps it. */
    private fun TestScope.sorted(card: AccountId?): ReconcileViewModel {
        val viewModel = viewModel(card, wide = true)
        memory.keep(viewModel.kept)
        backgroundScope.launch { viewModel.wide.collect {} }
        viewModel.pickedFile("statement.xls", SYNTHETIC_STATEMENT_FILE.encodeToByteArray())
        advanceUntilIdle()
        viewModel.compare()
        viewModel.ignoreRow(2)
        advanceUntilIdle()
        return viewModel
    }

    private fun cleared(viewModel: ReconcileViewModel) {
        val store = ViewModelStore()
        ViewModelProvider.create(store, viewModelFactory { initializer { viewModel } })[ReconcileViewModel::class]
        store.clear()
    }

    private fun TestScope.rowsOf(viewModel: ReconcileViewModel): List<Int>? {
        backgroundScope.launch { viewModel.wide.collect {} }
        advanceUntilIdle()
        return viewModel.wide.value?.rows?.mapNotNull { it.statement?.rowIndex }?.sorted()
    }

    @Test
    fun `WHEN a wide screen comes back EXPECT the file and the decisions`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        sorted(card)
        val expected = listOf(0, 1, 3)

        // Do
        val actual = rowsOf(viewModel(card, wide = true))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a narrow screen opens EXPECT it starts anew`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        sorted(card)
        val expected = ReconcileSession(card)

        // Do
        val actual = viewModel(card, wide = false).kept.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the memory is cleared EXPECT the shown screen back at its start`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val viewModel = sorted(card)
        val expected = ReconcilePage.Start to FileUi.Empty

        // Do
        memory.clear()
        advanceUntilIdle()

        // Check
        val actual = viewModel.ui.value.let { it.page to it.file }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the reconciliation was switched to another account EXPECT the route opens its own anew`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val other = card("Вторая")
        val viewModel = sorted(card)
        viewModel.selectAccount(other)
        advanceUntilIdle()
        val expected = ReconcileSession(card)

        // Do
        val actual = memory.sessionOf(card, wide = true).state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a widened narrow screen has no statement EXPECT the sorted one stays remembered`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        sorted(card)
        val expected = listOf(0, 1, 3)

        // Do
        memory.keep(memory.sessionOf(card, wide = false))
        val actual = rowsOf(viewModel(card, wide = true))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the screen goes while another file is read EXPECT the earlier one and its decisions`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val viewModel = sorted(card)
        val expected = viewModel.kept.state.value

        // Do
        viewModel.pickedFile("second.xls", SYNTHETIC_STATEMENT_FILE.encodeToByteArray())
        viewModel.pickedFile("third.xls", SYNTHETIC_STATEMENT_FILE.encodeToByteArray())
        cleared(viewModel)
        advanceUntilIdle()

        // Check
        val actual = viewModel.kept.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a reconciliation started from one card is about another EXPECT it opened from that card only`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val other = card("Вторая")
        val viewModel = sorted(card)
        viewModel.selectAccount(other)
        advanceUntilIdle()
        viewModel.compare()
        advanceUntilIdle()
        val expected = listOf(true, false)

        // Do
        val actual = listOf(other, card).map { memory.sessionOf(it, wide = true) === viewModel.kept }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sorted on a route without an account EXPECT it opened from the card of its account`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val viewModel = sorted(null)
        val expected = viewModel.kept

        // Do
        val actual = memory.sessionOf(card, wide = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account is switched while a file is read and the screen goes EXPECT the start`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val other = card("Вторая")
        val viewModel = sorted(card)
        val expected = ReconcilePage.Start to other

        // Do
        viewModel.pickedFile("second.xls", SYNTHETIC_STATEMENT_FILE.encodeToByteArray())
        viewModel.selectAccount(other)
        cleared(viewModel)
        advanceUntilIdle()

        // Check
        val actual = viewModel.kept.state.value.let { it.page to it.accountId }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation changed while away EXPECT it shown as it is now`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        fun input(amountMinor: Long) =
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, amountMinor, null, null), null, emptySet())
        val id = operations.create(input(115_000))
        sorted(card)
        operations.update(id, input(120_000))
        val expected = WideKind.Matched
        val viewModel = viewModel(card, wide = true)

        // Do
        backgroundScope.launch { viewModel.wide.collect {} }
        advanceUntilIdle()
        val actual = viewModel.wide.value?.rows?.firstOrNull { it.operation?.id == operations.observeOperation(id).first()?.id }?.kind

        // Check
        assertEquals(expected, actual)
    }
}
