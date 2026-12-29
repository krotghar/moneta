package app.moneta.core.database

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlOperationRepository
import app.moneta.core.database.repository.SqlRecurringOperationRepository
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.KeptPayments
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.recurring.ScheduleChange
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.account.AccountId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val today = LocalDate(2026, 12, 8)
private val past = LocalDate(2026, 12, 1)
private val tomorrow = LocalDate(2026, 12, 9)
private val card = AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null)

@OptIn(ExperimentalCoroutinesApi::class)
class KeptPaymentsTest {
    private val readInTransaction = mutableListOf<Boolean>()
    private val realDriver = newTestDriver()
    private val driver = object : SqlDriver by realDriver {
        override fun <R> executeQuery(
            identifier: Int?,
            sql: String,
            mapper: (SqlCursor) -> QueryResult<R>,
            parameters: Int,
            binders: (SqlPreparedStatement.() -> Unit)?,
        ): QueryResult<R> {
            readInTransaction += realDriver.currentTransaction() != null
            return realDriver.executeQuery(identifier, sql, mapper, parameters, binders)
        }
    }
    private val database = MonetaDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = NOW
    }
    private val writer = RecordWriter(database, clock, { authorId }, dispatcher)
    private val accounts = SqlAccountRepository(database, writer, { Uuid.random() }, dispatcher)
    private val operations = SqlOperationRepository(database, writer, { Uuid.random() }, dispatcher)
    private val recurring = SqlRecurringOperationRepository(database, writer, { Uuid.random() }, dispatcher)
    private val day = MutableStateFlow(today)
    private val keeper = KeptPayments(recurring, TodaySource { day })

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    private val first = RecurrenceRule(past, null, PeriodUnit.MONTH, 1)
    private val fifth = first.copy(monthDay = 5)

    private suspend fun rent(account: AccountId) = recurring.create(RecurringOperationInput(OperationDetails.Expense(account, 1_000, null, null), "rent", first))

    private suspend fun RecurringOperationId.moved(amount: Long = 1_000) {
        val stored = recurring.observeRecurringOperation(this).first()!!
        val details = (stored.details as OperationDetails.Expense).copy(amountMinor = amount)
        recurring.update(this, RecurringOperationInput(details, stored.comment, fifth, tomorrow), keepWaiting = listOf(past))
    }

    /** What waits by today, each with its rule. */
    private suspend fun waiting(): List<OccurrenceKey> =
        RecurringPlan.expected(recurring.observeRecurringOperations().first(), recurring.observeHandled().first(), today).map { it.key }

    @Test
    fun `WHEN the schedule changes with the amount EXPECT the waiting payment as it was`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(card)
        val id = rent(account)
        val expected = RecurringOperationInput(OperationDetails.Expense(account, 1_000, null, null), "rent", OneTimePlan.rule(past))

        // Do
        id.moved(amount = 9_000)
        val actual = recurring.observeRecurringOperation(ScheduleChange.keptId(id, past)).first()?.toInput()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payment was posted meanwhile EXPECT nothing kept`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(card)
        val id = rent(account)
        recurring.post(id, past, OperationInput(past, OperationDetails.Expense(account, 1_000, null, null), null, emptySet()))
        val expected = listOf(id)

        // Do
        id.moved()
        val actual = recurring.observeRecurringOperations().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payment is kept, taken back and kept again EXPECT it waiting once`() = runTest(dispatcher) {
        // Prepare
        val id = rent(accounts.create(card))
        val kept = ScheduleChange.keptId(id, past)
        id.moved()
        recurring.delete(kept)
        recurring.update(id, recurring.observeRecurringOperation(id).first()!!.toInput().copy(rule = first, trackFrom = null))
        val expected = listOf(OccurrenceKey(kept, past))

        // Do
        id.moved()
        val actual = waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another device posted the payment on the rule itself EXPECT the kept one dropped`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(card)
        val id = rent(account)
        id.moved()
        backgroundScope.launch { keeper.run() }
        runCurrent()
        val expected = emptyList<OccurrenceKey>()

        // Do
        recurring.post(id, past, OperationInput(past, OperationDetails.Expense(account, 1_000, null, null), null, emptySet()))
        runCurrent()
        val actual = waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rule awaits the kept date again EXPECT it waiting once`() = runTest(dispatcher) {
        // Prepare
        val id = rent(accounts.create(card))
        id.moved()
        backgroundScope.launch { keeper.run() }
        runCurrent()
        val expected = listOf(OccurrenceKey(id, past))

        // Do
        recurring.update(id, recurring.observeRecurringOperation(id).first()!!.toInput().copy(rule = first, trackFrom = null))
        runCurrent()
        val actual = waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the posting on the rule itself is deleted EXPECT the dropped payment waiting again`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(card)
        val id = rent(account)
        id.moved()
        backgroundScope.launch { keeper.run() }
        val posted = recurring.post(id, past, OperationInput(past, OperationDetails.Expense(account, 1_000, null, null), null, emptySet()))
        runCurrent()
        val expected = listOf(OccurrenceKey(ScheduleChange.keptId(id, past), past))

        // Do
        operations.delete(posted)
        runCurrent()
        val actual = waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one dropped payment can no longer be posted EXPECT the other one brought back`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(card)
        val dollars = card.copy(name = "Dollars", currency = CurrencyCode("USD"))
        val other = accounts.create(dollars)
        val transfer = OperationDetails.Transfer(account, 39_000, other, 100, null)
        val expense = OperationDetails.Expense(account, 1_000, null, null)
        val rules = listOf(transfer, expense).map { recurring.create(RecurringOperationInput(it, null, first)) }
        rules.forEach { recurring.update(it, RecurringOperationInput(expense, null, fifth, tomorrow), keepWaiting = listOf(past)) }
        val posted = rules.map { recurring.post(it, past, OperationInput(past, expense, null, emptySet())) }
        recurring.settleKept(today)
        accounts.update(other, dollars.copy(currency = card.currency))
        posted.forEach { operations.delete(it) }
        val expected = listOf(OccurrenceKey(ScheduleChange.keptId(rules.last(), past), past))

        // Do
        recurring.settleKept(today)
        val actual = waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a doubled payment is settled EXPECT all of it read in the transaction of the write`() = runTest(dispatcher) {
        // Prepare
        val id = rent(accounts.create(card))
        id.moved()
        recurring.update(id, recurring.observeRecurringOperation(id).first()!!.toInput().copy(rule = first, trackFrom = null))
        readInTransaction.clear()
        val expected = setOf(true)

        // Do
        recurring.settleKept(today)
        val actual = readInTransaction.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rules come before the skip written with them EXPECT the changed payment left waiting`() = runTest(dispatcher) {
        // Prepare
        val id = rent(accounts.create(card))
        id.moved()
        val kept = ScheduleChange.keptId(id, past)
        val stored = recurring.observeRecurringOperation(kept).first()!!.toInput()
        recurring.update(kept, stored.copy(details = (stored.details as OperationDetails.Expense).copy(amountMinor = 9)))
        recurring.skip(id, past)
        recurring.update(id, recurring.observeRecurringOperation(id).first()!!.toInput().copy(rule = first, trackFrom = null))
        val late = object : RecurringOperationRepository by recurring {
            override fun observeHandled() = flowOf(emptySet<OccurrenceKey>())
        }
        val expected = listOf(OccurrenceKey(kept, past))

        // Do
        backgroundScope.launch { KeptPayments(late, TodaySource { day }).run() }
        runCurrent()
        val actual = waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the rule leaves out a payment without a change of the schedule kept EXPECT nothing brought back`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(card)
        val id = rent(account)
        id.moved()
        recurring.delete(ScheduleChange.keptId(id, past))
        recurring.update(id, recurring.observeRecurringOperation(id).first()!!.toInput().copy(rule = first, trackFrom = null))
        operations.delete(recurring.post(id, past, OperationInput(past, OperationDetails.Expense(account, 1_000, null, null), null, emptySet())))
        recurring.update(id, recurring.observeRecurringOperation(id).first()!!.toInput().copy(rule = first.copy(startDate = tomorrow)))
        val expected = emptyList<OccurrenceKey>()

        // Do
        recurring.settleKept(today)
        val actual = waiting()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is doubled EXPECT the kept payment and other planned ones left alone`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(card)
        val id = rent(account)
        val planned = recurring.create(RecurringOperationInput(OperationDetails.Expense(account, 5, null, null), null, OneTimePlan.rule(past)))
        id.moved()
        val expected = setOf(OccurrenceKey(ScheduleChange.keptId(id, past), past), OccurrenceKey(planned, past))

        // Do
        backgroundScope.launch { keeper.run() }
        runCurrent()
        val actual = waiting().toSet()

        // Check
        assertEquals(expected, actual)
    }
}
