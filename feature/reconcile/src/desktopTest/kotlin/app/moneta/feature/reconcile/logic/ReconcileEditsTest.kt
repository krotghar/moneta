package app.moneta.feature.reconcile.logic

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.imports.statement.StatementParser
import app.moneta.imports.statement.model.StatementParseResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val day = LocalDate(2026, 11, 20)
private val purchase = Money(799, USD)

private const val GONE = "Операции больше нет"
private const val CHANGED = "Операцию изменили, посмотрите строку ещё раз"
private const val SUM_STEP = "Сумма поправлена по выписке"

private fun account(name: String, currency: CurrencyCode) =
    AccountInput(name, AccountType.CARD, currency, true, false, 0, LocalDate(2026, 1, 1), null)

@OptIn(ExperimentalCoroutinesApi::class)
class ReconcileEditsTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@ReconcileEditsTest.dispatcher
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
    private val recurring = application.koin.get<RecurringOperationRepository>()
    private val history = UndoHistory()
    private val messages = mutableListOf<String>()
    /** Not the background scope: a message sent last would be left unread. */
    private val listener = CoroutineScope(dispatcher)

    @AfterTest
    fun tearDown() {
        listener.cancel()
        application.close()
    }

    private fun edits(goalRepository: SavingsGoalRepository = goals): ReconcileEdits {
        val edits = ReconcileEdits(operations, accounts, goalRepository, recurring, history, CoroutineScope(dispatcher))
        listener.launch { edits.messages.collect { messages += it } }
        return edits
    }

    private suspend fun card(name: String = "Карта", currency: CurrencyCode = AMD) = accounts.create(account(name, currency))

    private suspend fun create(details: OperationDetails): Operation =
        read(operations.create(OperationInput(day, details, null, emptySet())))

    private suspend fun expense(card: AccountId, amountMinor: Long = 100_000) =
        create(OperationDetails.Expense(card, amountMinor, null, null))

    private suspend fun read(id: OperationId): Operation = operations.observeOperation(id).first()!!

    private suspend fun family(operation: Operation, comment: String? = operation.comment, details: OperationDetails = operation.details) =
        operations.update(operation.id, OperationInput(operation.date, details, comment, operation.tagIds))

    @Test
    fun `WHEN the amount is fixed EXPECT the row amount with the bank rate`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val shown = create(OperationDetails.Expense(card, 100_000, null, null, purchase, ConversionSource.MANUAL))
        val edits = edits()
        val expected = OperationDetails.Expense(card, 110_000, null, null, purchase, ConversionSource.BANK_CARD)

        // Do
        edits.fixAmount(shown, card, 110_000)
        advanceUntilIdle()

        // Check
        val actual = read(shown.id).details
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the fixed amount is undone EXPECT the amount and the rate source back`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val shown = create(OperationDetails.Expense(card, 100_000, null, null, purchase, ConversionSource.MANUAL))
        val edits = edits()
        edits.fixAmount(shown, card, 110_000)
        advanceUntilIdle()
        val expected = shown.details

        // Do
        history.undoLast()
        advanceUntilIdle()

        // Check
        val actual = read(shown.id).details
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the amount before the fix EXPECT theirs kept, a message and no step`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val shown = expense(card)
        family(shown, details = OperationDetails.Expense(card, 105_000, null, null))
        val edits = edits()
        val expected = Triple(OperationDetails.Expense(card, 105_000, null, null), listOf(CHANGED), null)

        // Do
        edits.fixAmount(shown, card, 110_000)
        advanceUntilIdle()

        // Check
        val actual = Triple(read(shown.id).details, messages.toList(), history.notice.value?.text)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation is gone before the fix EXPECT a message and no step`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val shown = expense(card)
        operations.delete(shown.id)
        val edits = edits()
        val expected = listOf(GONE) to null

        // Do
        edits.fixAmount(shown, card, 110_000)
        advanceUntilIdle()

        // Check
        val actual = messages.toList() to history.notice.value?.text
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the comment before the fix EXPECT it kept`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val shown = expense(card)
        family(shown, comment = "theirs")
        val edits = edits()
        val expected = "theirs" to OperationDetails.Expense(card, 110_000, null, null)

        // Do
        edits.fixAmount(shown, card, 110_000)
        advanceUntilIdle()

        // Check
        val actual = read(shown.id).let { it.comment to it.details }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the category after the fix EXPECT the undo keeps it`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val category = application.koin.get<CategoryRepository>()
            .create(CategoryInput(null, "Еда", CategoryKind.EXPENSE, false, 0, "restaurant"))
        val shown = expense(card)
        val edits = edits()
        edits.fixAmount(shown, card, 110_000)
        advanceUntilIdle()
        family(read(shown.id), details = OperationDetails.Expense(card, 110_000, category, null))
        val expected = OperationDetails.Expense(card, 100_000, category, null)

        // Do
        history.undoLast()
        advanceUntilIdle()

        // Check
        val actual = read(shown.id).details
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the amount after the fix EXPECT the undo leaves it`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val shown = expense(card)
        val edits = edits()
        edits.fixAmount(shown, card, 110_000)
        advanceUntilIdle()
        family(read(shown.id), details = OperationDetails.Expense(card, 120_000, null, null))
        val expected = OperationDetails.Expense(card, 120_000, null, null)

        // Do
        history.undoLast()
        advanceUntilIdle()

        // Check
        val actual = read(shown.id).details
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the fixed operation was reconciled EXPECT the undo leaves the amount`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val shown = expense(card)
        val edits = edits()
        edits.fixAmount(shown, card, 110_000)
        advanceUntilIdle()
        operations.markReconciled(setOf(shown.id))
        val expected = OperationDetails.Expense(card, 110_000, null, null)

        // Do
        history.undoLast()
        advanceUntilIdle()

        // Check
        val actual = read(shown.id).details
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the fix of a reconciled operation is undone EXPECT the mark back`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val id = expense(card).id
        operations.markReconciled(setOf(id))
        val edits = edits()
        edits.fixAmount(read(id), card, 110_000)
        advanceUntilIdle()
        val expected = true

        // Do
        history.undoLast()
        advanceUntilIdle()

        // Check
        val actual = read(id).reconciled
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer between currencies is fixed and undone EXPECT the other side untouched both times`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val dollars = card("Карта USD", USD)
        val shown = create(OperationDetails.Transfer(card, 100_000, dollars, 300, null))
        val edits = edits()
        val expected = listOf<OperationDetails>(OperationDetails.Transfer(card, 110_000, dollars, 300, null), shown.details)

        // Do
        edits.fixAmount(shown, card, 110_000)
        advanceUntilIdle()
        val fixed = read(shown.id).details
        history.undoLast()
        advanceUntilIdle()

        // Check
        val actual = listOf(fixed, read(shown.id).details)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN matched operations are marked EXPECT all of them reconciled in one step`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val first = expense(card)
        val second = expense(card, 200_000)
        val edits = edits()
        val expected = listOf(true, true) to "Отмечено сверенными: 2"

        // Do
        edits.markMatched(listOf(first, second))
        advanceUntilIdle()

        // Check
        val actual = listOf(first, second).map { read(it.id).reconciled } to history.notice.value?.text
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the mark is undone EXPECT only the operations marked by us cleared`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val ours = expense(card)
        val theirs = expense(card, 200_000)
        operations.markReconciled(setOf(theirs.id))
        val edits = edits()
        edits.markMatched(listOf(ours, theirs))
        advanceUntilIdle()
        val expected = listOf(false, true)

        // Do
        history.undoLast()
        advanceUntilIdle()

        // Check
        val actual = listOf(ours, theirs).map { read(it.id).reconciled }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one of the matched operations was changed EXPECT it not marked and a message`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val same = expense(card)
        val changed = expense(card, 200_000)
        family(changed, details = OperationDetails.Expense(card, 210_000, null, null))
        val edits = edits()
        val expected = listOf(true, false) to listOf(CHANGED)

        // Do
        edits.markMatched(listOf(same, changed))
        advanceUntilIdle()

        // Check
        val actual = listOf(same, changed).map { read(it.id).reconciled } to messages.toList()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family marked another sum again EXPECT the undo of our mark leaves theirs`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val ours = expense(card)
        val changed = expense(card, 200_000)
        val edits = edits()
        edits.markMatched(listOf(ours, changed))
        advanceUntilIdle()
        family(read(changed.id), details = OperationDetails.Expense(card, 210_000, null, null))
        operations.markReconciled(setOf(changed.id))
        val expected = listOf(false, true)

        // Do
        history.undoLast()
        advanceUntilIdle()

        // Check
        val actual = listOf(ours, changed).map { read(it.id).reconciled }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the moved operation was reconciled since EXPECT the undo leaves it there with the mark`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val second = card("Вторая")
        val shown = expense(card)
        val edits = edits()
        edits.move(shown, card, second)
        advanceUntilIdle()
        operations.markReconciled(setOf(shown.id))
        val expected = OperationDetails.Expense(second, 100_000, null, null) to true

        // Do
        history.undoLast()
        advanceUntilIdle()

        // Check
        val actual = read(shown.id).let { it.details to it.reconciled }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same file is picked again EXPECT its decisions can be brought back`() = runTest(dispatcher) {
        // Prepare
        val session = session()
        session.state.value = session.state.value.copy(ignored = setOf(1))
        val again = session().state.value.file
        val edits = edits()
        edits.replaceSession(session, "Выписка заменена") {
            session.state.value = session.state.value.copy(file = FileState.Loading)
            session.state.value = session.state.value.copy(file = again, ignored = emptySet())
        }
        val expected = setOf(1)

        // Do
        history.undoLast()

        // Check
        val actual = session.state.value.ignored
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the deletion is undone EXPECT the operation back`() = runTest(dispatcher) {
        // Prepare
        val shown = expense(card())
        val edits = edits()
        val expected = listOf(null, shown.id)

        // Do
        edits.delete(shown)
        advanceUntilIdle()
        val deleted = operations.observeOperation(shown.id).first()?.id
        history.undoLast()
        advanceUntilIdle()

        // Check
        val actual = listOf(deleted, operations.observeOperation(shown.id).first()?.id)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family posted the deleted payment again EXPECT the undo refused with the reason and one payment`() = runTest(dispatcher) {
        // Prepare
        val rent = OperationDetails.Expense(card(), 100_000, null, null)
        val payment = OperationInput(day, rent, null, emptySet())
        val rule = recurring.create(RecurringOperationInput(rent, null, RecurrenceRule(day, day, PeriodUnit.MONTH, 1), null))
        val shown = read(recurring.post(rule, day, payment))
        edits().delete(shown)
        advanceUntilIdle()
        val theirs = recurring.post(rule, day, payment)
        val expected = "Не вернуть: этот платёж уже провели или пропустили" to listOf(theirs)

        // Do
        history.undoLast()
        advanceUntilIdle()

        // Check
        val actual = history.notice.value?.text to operations.observeOperations().first().map { it.id }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation is gone before the deletion EXPECT a message and no step`() = runTest(dispatcher) {
        // Prepare
        val shown = expense(card())
        operations.delete(shown.id)
        val edits = edits()
        val expected = listOf(GONE) to null

        // Do
        edits.delete(shown)
        advanceUntilIdle()

        // Check
        val actual = messages.toList() to history.notice.value?.text
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the operation before the deletion EXPECT it kept with a message`() = runTest(dispatcher) {
        // Prepare
        val shown = expense(card())
        family(shown, comment = "theirs")
        val edits = edits()
        val expected = shown.id to listOf(CHANGED)

        // Do
        edits.delete(shown)
        advanceUntilIdle()

        // Check
        val actual = operations.observeOperation(shown.id).first()?.id to messages.toList()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the target account is in another currency EXPECT nothing written`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val dollars = card("Доллары", USD)
        val shown = expense(card)
        val edits = edits()
        val expected = shown

        // Do
        edits.move(shown, card, dollars)
        advanceUntilIdle()
        val actual = read(shown.id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the move is undone EXPECT the account and the mark back`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val second = card("Вторая")
        val id = expense(card).id
        operations.markReconciled(setOf(id))
        val shown = read(id)
        val edits = edits()
        val expected = listOf(OperationDetails.Expense(second, 100_000, null, null) to false, shown.details to true)

        // Do
        edits.move(shown, card, second)
        advanceUntilIdle()
        val moved = read(id).let { it.details to it.reconciled }
        history.undoLast()
        advanceUntilIdle()

        // Check
        val actual = listOf(moved, read(id).let { it.details to it.reconciled })
        assertEquals(expected, actual)
    }

    /** The account was deleted by another device; the moved operation was the last thing on it. */
    private fun movedOffDeletedAccount(startBalance: Long) = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(account("Карта", AMD).copy(startBalanceMinor = startBalance))
        val second = card("Вторая")
        val shown = expense(card)
        val queries = application.koin.get<MonetaDatabase>().accountQueries
        queries.softDelete(1, 1, card.value.toString())
        val edits = edits()
        val expected = shown.details to 1L

        // Do
        edits.move(shown, card, second)
        advanceUntilIdle()
        history.undoLast()
        advanceUntilIdle()
        val actual = read(shown.id).details to queries.selectByIdIncludingDeleted(card.value.toString()).executeAsOne().deleted_at

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the move of the last operation off a deleted account is undone EXPECT it back there`() = movedOffDeletedAccount(startBalance = 0)

    @Test
    fun `WHEN the move off a deleted account with money is undone EXPECT it back and the account deleted as before`() =
        movedOffDeletedAccount(startBalance = 50_000)

    @Test
    fun `WHEN the target account is deleted before the move EXPECT it named and nothing written`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val gone = card("Вторая")
        val shown = expense(card)
        accounts.delete(gone)
        val edits = edits()
        val expected = shown.details to listOf("Счёт удалён — выберите другой")

        // Do
        edits.move(shown, card, gone)
        advanceUntilIdle()

        // Check
        val actual = read(shown.id).details to messages.toList()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family moved the operation again EXPECT the undo of the move leaves it`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val second = card("Вторая")
        val third = card("Третья")
        val shown = expense(card)
        val edits = edits()
        edits.move(shown, card, second)
        advanceUntilIdle()
        family(read(shown.id), details = OperationDetails.Expense(third, 100_000, null, null))
        val expected = OperationDetails.Expense(third, 100_000, null, null)

        // Do
        history.undoLast()
        advanceUntilIdle()

        // Check
        val actual = read(shown.id).details
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation is linked to a goal EXPECT it not moved`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val second = card("Вторая")
        val shown = expense(card)
        val linked = object : SavingsGoalRepository by goals {
            override suspend fun goalOf(operationId: OperationId) = SavingsGoalId(Uuid.random())
        }
        val edits = edits(linked)
        val expected = shown.details to listOf("Операция связана с целью: счёт меняется в форме")

        // Do
        edits.move(shown, card, second)
        advanceUntilIdle()

        // Check
        val actual = read(shown.id).details to messages.toList()
        assertEquals(expected, actual)
    }

    private fun session(text: String = SYNTHETIC_STATEMENT_FILE): KeptSession {
        val parsed = StatementParser.parse("statement.xls", text) as StatementParseResult.Parsed
        return KeptSession(null).also { it.state.value = it.state.value.copy(file = FileState.Loaded(parsed.statement)) }
    }

    @Test
    fun `WHEN an ignored row and a kept operation are undone EXPECT no decisions left`() = runTest(dispatcher) {
        // Prepare
        val id = expense(card()).id
        val session = session()
        val edits = edits()
        edits.ignoreRow(session, 1)
        edits.keepOperation(session, id)
        val expected = emptySet<Int>() to emptySet<OperationId>()

        // Do
        history.undoLast()
        history.undoLast()

        // Check
        val actual = session.state.value.let { it.ignored to it.kept }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the statement is replaced and it is undone EXPECT the earlier file and decisions`() = runTest(dispatcher) {
        // Prepare
        val session = session()
        session.state.value = session.state.value.copy(ignored = setOf(1), page = ReconcilePage.Result)
        val expected = session.state.value
        val edits = edits()
        edits.replaceSession(session, "Выписка заменена") {
            session.state.value = session.state.value.copy(file = FileState.Failed(FileError.NoTable), ignored = emptySet(), page = ReconcilePage.Start)
        }

        // Do
        history.undoLast()

        // Check
        val actual = session.state.value
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another statement has come since EXPECT the undo of an ignored row refused`() = runTest(dispatcher) {
        // Prepare
        val session = session()
        val edits = edits()
        edits.ignoreRow(session, 1)
        val other = session(SYNTHETIC_STATEMENT_FILE.replace("BIG MARKET", "OTHER MARKET")).state.value.file
        session.state.value = session.state.value.copy(file = other, ignored = setOf(1))
        val expected = setOf(1)

        // Do
        history.undoLast()

        // Check
        val actual = session.state.value.ignored
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z follows the click at once EXPECT that very write taken back`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val first = expense(card)
        val second = expense(card, 200_000)
        val edits = edits()
        edits.fixAmount(first, card, 110_000)
        advanceUntilIdle()
        val expected = Triple(true, 110_000L, 200_000L)

        // Do
        edits.fixAmount(second, card, 210_000)
        val taken = edits.undoAfterWrites()
        advanceUntilIdle()

        // Check
        val amounts = listOf(first, second).map { (read(it.id).details as OperationDetails.Expense).amountMinor }
        val actual = Triple(taken, amounts[0], amounts[1])
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z follows a refused write EXPECT the step before it kept`() = runTest(dispatcher) {
        // Prepare
        val card = card()
        val first = expense(card)
        val second = expense(card, 200_000)
        operations.delete(second.id)
        val edits = edits()
        edits.fixAmount(first, card, 110_000)
        advanceUntilIdle()
        val expected = OperationDetails.Expense(card, 110_000, null, null)

        // Do
        edits.fixAmount(second, card, 210_000)
        edits.undoAfterWrites()
        advanceUntilIdle()

        // Check
        val actual = read(first.id).details
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is being written EXPECT Ctrl+Z left to the shell`() = runTest(dispatcher) {
        // Prepare
        val edits = edits()

        // Do
        val actual = edits.undoAfterWrites()

        // Check
        assertEquals(false, actual)
    }
}
