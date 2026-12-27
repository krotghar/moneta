package app.moneta.core.database

import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlOperationRepository
import app.moneta.core.database.repository.SqlRecurringOperationRepository
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val accountUuid = Uuid.parse("00000000-0000-0000-0000-000000000011")
private val november = LocalDate(2026, 11, 5)
private val december = LocalDate(2026, 12, 5)
private val card = AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null)
private val details = OperationDetails.Expense(AccountId(accountUuid), 150_000, null, null)
private val rent = RecurringOperationInput(details, null, RecurrenceRule(LocalDate(2026, 1, 5), null, PeriodUnit.MONTH, 1))
private val paidInTime = OperationInput(november, details, null, emptySet())
private val paidLate = OperationInput(LocalDate(2026, 12, 4), details, null, emptySet())

/** A payment is not awaited while an operation it was posted with is alive, whichever of its postings that is. */
class PostedOccurrenceTest {
    private val ids = ArrayDeque(listOf(accountUuid))
    private val nextId = { ids.removeFirstOrNull() ?: Uuid.random() }
    private val driver = newTestDriver()
    private val database = MonetaDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private var now = 1_700_000_000_000
    private val clock = object : Clock {
        override fun now() = Instant.fromEpochMilliseconds(now++)
    }
    private val writer = RecordWriter(database, clock, { AuthorId(Uuid.NIL) }, dispatcher)
    private val accounts = SqlAccountRepository(database, writer, nextId, dispatcher)
    private val operations = SqlOperationRepository(database, writer, nextId, dispatcher)
    private val recurring = SqlRecurringOperationRepository(database, writer, nextId, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    private suspend fun rule(): RecurringOperationId {
        accounts.create(card)
        return recurring.create(rent)
    }

    private suspend fun handledDates(): Set<LocalDate> = recurring.observeHandled().first().map { it.date }.toSet()

    private suspend fun postAndDelete(rule: RecurringOperationId, date: LocalDate, input: OperationInput = paidInTime): OperationId =
        recurring.post(rule, date, input).also { operations.delete(it) }

    @Test
    fun `WHEN payment posted twice and the first operation restored EXPECT it is not awaited`() = runTest(dispatcher) {
        // Prepare
        val rule = rule()
        val first = postAndDelete(rule, november)
        postAndDelete(rule, november)
        val expected = setOf(november)

        // Do
        operations.restore(first)
        val actual = handledDates()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first operation of a payment restored EXPECT it cannot be posted or skipped`() = runTest(dispatcher) {
        // Prepare
        val rule = rule()
        val first = postAndDelete(rule, november)
        postAndDelete(rule, november)
        operations.restore(first)
        val expected = listOf(first)

        // Do
        assertFailsWith<DomainException.Conflict> { recurring.post(rule, november, paidInTime) }
        assertFailsWith<DomainException.Conflict> { recurring.skip(rule, november) }
        val actual = operations.observeOperations().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN both operations of a payment alive and the last deleted EXPECT it is not awaited`() = runTest(dispatcher) {
        // Prepare
        val rule = rule()
        val first = postAndDelete(rule, november)
        val second = recurring.post(rule, november, paidInTime)
        operations.restore(first)
        val expected = setOf(november)

        // Do
        operations.delete(second)
        val actual = handledDates()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first operation of a payment is alive again EXPECT the last one not restored in bulk`() = runTest(dispatcher) {
        // Prepare
        val rule = rule()
        val first = postAndDelete(rule, november)
        val second = recurring.post(rule, november, paidInTime)
        val deleted = operations.deleteAll(setOf(second))
        operations.restore(first)
        val expected = emptySet<OperationId>() to listOf(first)

        // Do
        val restored = operations.restoreAll(deleted)
        val actual = restored to operations.observeOperations().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first operation deleted in bulk and the payment posted again EXPECT it not restored in bulk`() = runTest(dispatcher) {
        // Prepare
        val rule = rule()
        val first = postAndDelete(rule, november)
        postAndDelete(rule, november)
        operations.restore(first)
        val deleted = operations.deleteAll(setOf(first))
        val last = recurring.post(rule, november, paidInTime)
        val expected = emptySet<OperationId>() to listOf(last)

        // Do
        val restored = operations.restoreAll(deleted)
        val actual = restored to operations.observeOperations().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    /** A payment with two live operations, as after two people posted it offline: the occurrence remembers the last one. */
    private suspend fun postedTwice(rule: RecurringOperationId): Pair<OperationId, OperationId> {
        val forgotten = postAndDelete(rule, november)
        val remembered = recurring.post(rule, november, paidInTime)
        operations.restore(forgotten)
        return forgotten to remembered
    }

    private suspend fun liveIds(): Set<OperationId> = operations.observeOperations().first().map { it.id }.toSet()

    @Test
    fun `WHEN one of two live operations of a payment deleted in bulk EXPECT either brought back`() = runTest(dispatcher) {
        // Prepare
        val (forgotten, remembered) = postedTwice(rule())
        val expected = List(2) { setOf(forgotten, remembered) }

        // Do
        val actual = listOf(remembered, forgotten).map { id ->
            operations.restoreAll(operations.deleteAll(setOf(id)))
            liveIds()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN both live operations of a payment deleted in bulk EXPECT both brought back in any order and again`() = runTest(dispatcher) {
        // Prepare
        val (forgotten, remembered) = postedTwice(rule())
        val both = setOf(forgotten, remembered)
        val expected = List(4) { both to both }

        // Do
        val actual = List(4) { turn ->
            val asked = if (turn < 2) listOf(forgotten, remembered) else listOf(remembered, forgotten)
            val deleted = operations.deleteAll(asked.toSet())
            operations.restoreAll(if (turn % 2 == 0) deleted else deleted.reversed()) to liveIds()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN both operations of a payment deleted in bulk and it is posted again EXPECT neither brought back`() = runTest(dispatcher) {
        // Prepare
        val rule = rule()
        val (forgotten, remembered) = postedTwice(rule)
        val deleted = operations.deleteAll(setOf(forgotten, remembered))
        val last = recurring.post(rule, november, paidInTime)
        val expected = emptySet<OperationId>() to setOf(last)

        // Do
        val actual = operations.restoreAll(deleted) to liveIds()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations of two deletions of one payment restored together EXPECT only the first of them back`() = runTest(dispatcher) {
        // Prepare
        val rule = rule()
        val first = operations.deleteAll(setOf(recurring.post(rule, november, paidInTime)))
        val second = operations.deleteAll(setOf(recurring.post(rule, november, paidInTime)))
        val expected = setOf(first.single().operation.id)

        // Do
        operations.restoreAll(first + second)
        val actual = liveIds()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all operations of a payment deleted EXPECT it is awaited again`() = runTest(dispatcher) {
        // Prepare
        val rule = rule()
        val first = postAndDelete(rule, november)
        postAndDelete(rule, november)
        operations.restore(first)
        val expected = emptySet<LocalDate>()

        // Do
        operations.delete(first)
        val actual = handledDates()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the middle of three operations of a payment restored EXPECT it is not awaited`() = runTest(dispatcher) {
        // Prepare
        val rule = rule()
        postAndDelete(rule, november)
        val second = postAndDelete(rule, november)
        postAndDelete(rule, november)
        val expected = setOf(november)

        // Do
        operations.restore(second)
        val actual = handledDates()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payment skipped and taken back and its operation restored EXPECT it is not awaited`() = runTest(dispatcher) {
        // Prepare
        val rule = rule()
        val posted = postAndDelete(rule, november)
        recurring.skip(rule, november)
        recurring.unskip(rule, november)
        val expected = setOf(november)

        // Do
        operations.restore(posted)
        val actual = handledDates()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a payment has two live operations EXPECT the extra one does not close the next payment`() = runTest(dispatcher) {
        // Prepare
        val rule = rule()
        val first = postAndDelete(rule, november, paidLate)
        recurring.post(rule, november, paidInTime)
        operations.restore(first)
        val expected = setOf(november)

        // Do
        postAndDelete(rule, december)
        val actual = handledDates()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the extra operation is not the first one EXPECT it does not close the next payment either`() = runTest(dispatcher) {
        // Prepare
        val rule = rule()
        postAndDelete(rule, november)
        val second = postAndDelete(rule, november, paidLate)
        recurring.post(rule, november, paidInTime)
        operations.restore(second)
        val expected = setOf(november)

        // Do
        postAndDelete(rule, december)
        val actual = handledDates()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first operation of the next payment dated close to the previous one EXPECT it closes its own payment`() = runTest(dispatcher) {
        // Prepare
        val rule = rule()
        postAndDelete(rule, november)
        val early = postAndDelete(rule, december, paidInTime)
        postAndDelete(rule, december)
        postAndDelete(rule, november)
        val expected = setOf(december)

        // Do
        operations.restore(early)
        val actual = handledDates()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN imported operation has the rule EXPECT it does not close a payment`() = runTest(dispatcher) {
        // Prepare
        val rule = rule()
        operations.create(paidInTime, ExternalRef(ExternalSource.ZENMONEY, "zm-1"), null, rule)
        val expected = emptySet<LocalDate>()

        // Do
        postAndDelete(rule, november)
        val actual = handledDates()

        // Check
        assertEquals(expected, actual)
    }
}
