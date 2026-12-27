package app.moneta.feature.reconcile.logic

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.operation.ConversionSource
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
import app.moneta.core.navigation.OperationEditorRoute
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
import kotlin.test.assertNotNull

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val today = LocalDate(2026, 12, 1)

private val cardInput = AccountInput("Карта", AccountType.CARD, AMD, true, false, 0, LocalDate(2026, 1, 1), null)
private val secondCardInput = AccountInput("Вторая карта", AccountType.CARD, AMD, true, false, 0, LocalDate(2026, 1, 1), null)
private val usdCardInput = AccountInput("Карта USD", AccountType.CARD, USD, true, false, 0, LocalDate(2026, 1, 1), null)

@OptIn(ExperimentalCoroutinesApi::class)
class ReconcileViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@ReconcileViewModelTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val accounts = application.koin.get<AccountRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val recurring = application.koin.get<RecurringOperationRepository>()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        application.close()
    }

    private fun viewModel(accountId: AccountId?) = ReconcileViewModel(
        accountId,
        operations,
        accounts,
        application.koin.get<CategoryRepository>(),
        application.koin.get<PayeeRepository>(),
        { flowOf(today) },
        recurring,
        dispatcher,
    )

    private fun expense(account: AccountId, amountMinor: Long, date: LocalDate, original: Money? = null) = OperationInput(
        date,
        OperationDetails.Expense(account, amountMinor, null, null, original, if (original != null) ConversionSource.BANK_CARD else null),
        null,
        emptySet(),
    )

    private suspend fun TestScope.compared(viewModel: ReconcileViewModel): ReconcileViewModel {
        viewModel.pickedFile("statement.xls", SYNTHETIC_STATEMENT_FILE.encodeToByteArray())
        advanceUntilIdle()
        viewModel.compare()
        advanceUntilIdle()
        return viewModel
    }

    @Test
    fun `WHEN the statement currency differs from the account EXPECT the currency error`() = runTest(dispatcher) {
        // Prepare
        val usdCard = accounts.create(usdCardInput)
        val viewModel = viewModel(usdCard)
        val expected = FileUi.Error(ReconcileTexts.errorCurrency("AMD", "USD"), null)

        // Do
        viewModel.pickedFile("statement.xls", SYNTHETIC_STATEMENT_FILE.encodeToByteArray())
        advanceUntilIdle()

        // Check
        val actual = viewModel.ui.value.file
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the file is not a statement EXPECT the no table error`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = viewModel(card)
        val expected = FileUi.Error(ReconcileTexts.ERROR_NO_TABLE_TITLE, ReconcileTexts.ERROR_NO_TABLE_TEXT)

        // Do
        viewModel.pickedFile("data.csv", NOT_A_STATEMENT.encodeToByteArray())
        advanceUntilIdle()

        // Check
        val actual = viewModel.ui.value.file
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a similar operation is linked and fixed EXPECT its amount is the row amount and the original stays`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val original = Money(799, USD)
        val id = operations.create(expense(card, 300_000, LocalDate(2026, 11, 10), original))
        val viewModel = compared(viewModel(card))
        val expected = OperationDetails.Expense(card, 310_000, null, null, original, ConversionSource.BANK_CARD)

        // Do
        viewModel.linkAndFix(rowIndex = 1, operationId = id)
        advanceUntilIdle()

        // Check
        val actual = operations.observeOperation(id).first()?.details
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account sorting first appears EXPECT the statement stays with its account`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = viewModel(null)
        // The chips are on screen before a file can be picked.
        advanceUntilIdle()
        viewModel.pickedFile("statement.xls", SYNTHETIC_STATEMENT_FILE.encodeToByteArray())
        advanceUntilIdle()
        val expected = card to ReconcilePage.Result

        // Do
        accounts.create(cardInput.copy(name = "Альфа"))
        advanceUntilIdle()
        viewModel.compare()
        advanceUntilIdle()

        // Check
        val actual = viewModel.ui.value.let { it.selectedAccountId to it.page }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account of the result is archived EXPECT the start instead of another account`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        accounts.create(secondCardInput)
        val viewModel = compared(viewModel(card))
        val expected = ReconcilePage.Start to null

        // Do
        accounts.update(card, cardInput.copy(archived = true))
        advanceUntilIdle()

        // Check
        val actual = viewModel.ui.value.let { it.page to it.result }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN compared after its account is gone EXPECT the other one without the old decisions`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        accounts.create(secondCardInput)
        val viewModel = compared(viewModel(card))
        viewModel.ignoreRow(2)
        accounts.update(card, cardInput.copy(archived = true))
        advanceUntilIdle()
        val expected = listOf(0, 1, 2, 3)

        // Do
        viewModel.compare()
        advanceUntilIdle()

        // Check
        val actual = viewModel.ui.value.result?.missingApp?.rows?.map { it.index }?.sorted()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row is ignored EXPECT the difference stays`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = compared(viewModel(card))
        val expected = assertNotNull(viewModel.ui.value.result).summary

        // Do
        viewModel.ignoreRow(2)
        advanceUntilIdle()

        // Check
        val actual = assertNotNull(viewModel.ui.value.result).summary
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row is ignored EXPECT it leaves the tab`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = compared(viewModel(card))
        val expected = listOf(0, 1, 3)

        // Do
        viewModel.ignoreRow(2)
        advanceUntilIdle()

        // Check
        val actual = assertNotNull(viewModel.ui.value.result).missingApp.rows.map { it.index }.sorted()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is deleted and the deletion is undone EXPECT the operation is live again`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(expense(card, 77_700, LocalDate(2026, 11, 20)))
        val viewModel = compared(viewModel(card))
        val expected = id

        // Do
        viewModel.deleteOperation(id)
        advanceUntilIdle()
        viewModel.undo(viewModel.messages.first().undo!!)
        advanceUntilIdle()

        // Check
        val actual = operations.observeOperation(id).first()?.id
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family posted the deleted payment again EXPECT the undo refused with the reason and one payment`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val payment = expense(card, 77_700, LocalDate(2026, 11, 20))
        val rule = recurring.create(
            RecurringOperationInput(payment.details, null, RecurrenceRule(payment.date, payment.date, PeriodUnit.MONTH, 1), null),
        )
        val ours = recurring.post(rule, payment.date, payment)
        val viewModel = compared(viewModel(card))
        viewModel.deleteOperation(ours)
        advanceUntilIdle()
        val undo = viewModel.messages.first().undo!!
        val theirs = recurring.post(rule, payment.date, payment)
        val expected = "Не вернуть: этот платёж уже провели или пропустили" to listOf(theirs)

        // Do
        viewModel.undo(undo)
        advanceUntilIdle()

        // Check
        val actual = viewModel.messages.first().text to operations.observeOperations().first().map { it.id }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is deleted EXPECT it is gone from the account`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val id = operations.create(expense(card, 77_700, LocalDate(2026, 11, 20)))
        val viewModel = compared(viewModel(card))
        val expected: OperationId? = null

        // Do
        viewModel.deleteOperation(id)
        advanceUntilIdle()

        // Check
        val actual = operations.observeOperation(id).first()?.id
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is moved to another account EXPECT its account changes`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val second = accounts.create(secondCardInput)
        val id = operations.create(expense(card, 77_700, LocalDate(2026, 11, 20)))
        val viewModel = compared(viewModel(card))
        val expected = OperationDetails.Expense(second, 77_700, null, null)

        // Do
        viewModel.moveToAccount(id, second)
        advanceUntilIdle()

        // Check
        val actual = operations.observeOperation(id).first()?.details
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN matched operations are marked EXPECT only the matched one gets the flag`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val matched = operations.create(expense(card, 120_000, LocalDate(2026, 11, 5)))
        val unmatched = operations.create(expense(card, 77_700, LocalDate(2026, 11, 20)))
        val viewModel = compared(viewModel(card))
        val expected = listOf(true, false)

        // Do
        viewModel.markMatched()
        advanceUntilIdle()

        // Check
        val actual = listOf(matched, unmatched).map { operations.observeOperation(it).first()?.reconciled }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row is added as an operation EXPECT the entry route is prefilled from the row`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = compared(viewModel(card))
        val expected = OperationEditorRoute(
            prefillAccountId = card.value.toString(),
            prefillKind = "EXPENSE",
            prefillAmountMinor = 310_000,
            prefillDate = "2026-11-10",
            prefillComment = "TEST COFFEE",
            prefillOriginalAmountMinor = 799,
            prefillOriginalCurrency = "USD",
        )

        // Do
        val actual = viewModel.addAsOperation(1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the second file is picked EXPECT the decisions of the first are dropped`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val viewModel = compared(viewModel(card))
        viewModel.ignoreRow(2)
        advanceUntilIdle()
        val expected = listOf(0, 1, 2, 3)

        // Do
        viewModel.pickedFile("again.xls", SYNTHETIC_STATEMENT_FILE.encodeToByteArray())
        advanceUntilIdle()
        viewModel.compare()
        advanceUntilIdle()

        // Check
        val actual = assertNotNull(viewModel.ui.value.result).missingApp.rows.map { it.index }.sorted()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer between accounts of one currency is fixed EXPECT both sides get the row amount`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val second = accounts.create(secondCardInput)
        val id = operations.create(OperationInput(LocalDate(2026, 11, 5), OperationDetails.Transfer(card, 115_000, second, 115_000, null), null, emptySet()))
        val viewModel = compared(viewModel(card))
        val expected = OperationDetails.Transfer(card, 120_000, second, 120_000, null)

        // Do
        viewModel.linkAndFix(rowIndex = 0, operationId = id)
        advanceUntilIdle()

        // Check
        val actual = operations.observeOperation(id).first()?.details
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer between currencies is fixed EXPECT only the side of the account changes`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val usdCard = accounts.create(usdCardInput)
        val id = operations.create(OperationInput(LocalDate(2026, 11, 5), OperationDetails.Transfer(card, 115_000, usdCard, 300, null), null, emptySet()))
        val viewModel = compared(viewModel(card))
        val expected = OperationDetails.Transfer(card, 120_000, usdCard, 300, null)

        // Do
        viewModel.linkAndFix(rowIndex = 0, operationId = id)
        advanceUntilIdle()

        // Check
        val actual = operations.observeOperation(id).first()?.details
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another account is selected EXPECT the decisions of the first are dropped`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)
        val second = accounts.create(secondCardInput)
        val viewModel = compared(viewModel(card))
        viewModel.ignoreRow(2)
        advanceUntilIdle()
        val expected = listOf(0, 1, 2, 3)

        // Do
        viewModel.selectAccount(second)
        viewModel.compare()
        advanceUntilIdle()
        val actual = assertNotNull(viewModel.ui.value.result).missingApp.rows.map { it.index }.sorted()

        // Check
        assertEquals(expected, actual)
    }
}
