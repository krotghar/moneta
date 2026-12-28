package app.moneta.core.database

import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlOperationRepository
import app.moneta.core.database.repository.SqlRecurringOperationRepository
import app.moneta.core.database.repository.SqlTagRepository
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val accountUuid = Uuid.parse("00000000-0000-0000-0000-000000000011")
private val recurringUuid = Uuid.parse("00000000-0000-0000-0000-000000000071")

private val card = AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null)
private val plannedDate = LocalDate(2026, 12, 5)
private val postedDate = LocalDate(2026, 12, 7)
private val rentOperation = OperationInput(postedDate, OperationDetails.Expense(AccountId(accountUuid), 150_000, null, null), "rent", emptySet())
private val weeklyWithCount = RecurringOperationInput(
    details = OperationDetails.Expense(AccountId(accountUuid), 150_000, null, null),
    comment = null,
    rule = RecurrenceRule(
        LocalDate(2026, 12, 2), null, PeriodUnit.WEEK, 2, weekdays = setOf(DayOfWeek.WEDNESDAY, DayOfWeek.SATURDAY), count = 6,
    ),
    trackFrom = LocalDate(2026, 12, 20),
)
private val monthlyOnLastDay = RecurringOperationInput(
    details = OperationDetails.Expense(AccountId(accountUuid), 150_000, null, null),
    comment = null,
    rule = RecurrenceRule(LocalDate(2026, 12, 5), null, PeriodUnit.MONTH, 1, monthDay = 31),
)
private val rentKey = { id: RecurringOperationId -> OccurrenceKey(id, plannedDate) }

private val rentRef = ExternalRef(ExternalSource.ZENMONEY, "zm-reminder-1")
private val rent = RecurringOperationInput(
    details = OperationDetails.Expense(AccountId(accountUuid), 150_000, null, null),
    comment = "rent",
    rule = RecurrenceRule(LocalDate(2026, 1, 5), LocalDate(2026, 12, 5), PeriodUnit.MONTH, 1),
)

class RecurringOperationRepositoryTest {
    private val ids = ArrayDeque(listOf(accountUuid, recurringUuid))
    private val nextId = { ids.removeFirstOrNull() ?: Uuid.random() }
    private val driver = newTestDriver()
    private val database = MonetaDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = NOW
    }
    private val writer = RecordWriter(database, clock, { authorId }, dispatcher)
    private val accounts = SqlAccountRepository(database, writer, nextId, dispatcher)
    private val repository = SqlRecurringOperationRepository(database, writer, nextId, dispatcher)
    private val operations = SqlOperationRepository(database, writer, nextId, dispatcher)
    private val tags = SqlTagRepository(database, writer, nextId, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN recurring operation created EXPECT rule and details observed`() = runTest(dispatcher) {
        // Prepare
        accounts.create(
            AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null),
        )
        val expected = listOf(
            RecurringOperation(
                id = RecurringOperationId(recurringUuid),
                details = rent.details,
                comment = "rent",
                rule = rent.rule,
                externalRef = null,
                meta = RecordMeta(NOW, NOW, null, authorId),
            ),
        )

        // Do
        repository.create(rent)
        val actual = repository.observeRecurringOperations().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recurring operation deleted EXPECT findByExternalRef still returns it with deletedAt`() =
        runTest(dispatcher) {
            // Prepare
            val expected = NOW
            accounts.create(
                AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null),
            )
            val id = repository.create(rent, rentRef)

            // Do
            repository.delete(id)
            val actual = repository.findByExternalRef(rentRef)?.meta?.deletedAt

            // Check
            assertEquals(expected, actual)
        }

    @Test
    fun `WHEN rule with weekdays count and track from created EXPECT all fields read back`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val expected = weeklyWithCount.rule to weeklyWithCount.trackFrom

        // Do
        repository.create(weeklyWithCount)
        val created = repository.observeRecurringOperations().first().single()
        val actual = created.rule to created.trackFrom

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule updated with month day EXPECT month day and cleared track from stored`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(weeklyWithCount)
        val expected = monthlyOnLastDay.rule to null

        // Do
        repository.update(id, monthlyOnLastDay)
        val updated = repository.observeRecurringOperation(id).first()
        val actual = updated?.rule to updated?.trackFrom

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence posted EXPECT operation linked to rule and occurrence handled`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        val expected = id to setOf(rentKey(id))

        // Do
        val operationId = repository.post(id, plannedDate, rentOperation)
        val actual = operations.observeOperation(operationId).first()?.recurringOperationId to repository.observeHandled().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence posted on another day EXPECT occurrence keeps planned date`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        val expected = Pair(postedDate, setOf(rentKey(id)))

        // Do
        val operationId = repository.post(id, plannedDate, rentOperation)
        val actual = Pair(operations.observeOperation(operationId).first()?.date, repository.observeHandled().first())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence posted with rule update EXPECT rule amount changed`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        val update = rent.copy(details = OperationDetails.Expense(AccountId(accountUuid), 170_000, null, null))
        val expected = update.details

        // Do
        repository.post(id, plannedDate, rentOperation, update)
        val actual = repository.observeRecurringOperation(id).first()?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence posted without rule update EXPECT rule amount kept`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        val expected = rent.details

        // Do
        repository.post(id, plannedDate, rentOperation)
        val actual = repository.observeRecurringOperation(id).first()?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is deleted before posting EXPECT not found and nothing written`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        repository.delete(id)
        val expected = Triple(DomainException.NotFound::class, emptyList<Operation>(), emptySet<OccurrenceKey>())

        // Do
        val error = assertFailsWith<DomainException.NotFound> { repository.post(id, plannedDate, rentOperation) }
        val actual = Triple(error::class, operations.observeOperations(OperationFilter()).first(), repository.observeHandled().first())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence skipped EXPECT it is handled`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        val expected = setOf(rentKey(id))

        // Do
        repository.skip(id, plannedDate)
        val actual = repository.observeHandled().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN skip taken back EXPECT occurrence not handled`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        repository.skip(id, plannedDate)
        val expected = emptySet<OccurrenceKey>()

        // Do
        repository.unskip(id, plannedDate)
        val actual = repository.observeHandled().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN skip taken back and skipped again EXPECT occurrence handled without unique violation`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        repository.skip(id, plannedDate)
        repository.unskip(id, plannedDate)
        val expected = setOf(rentKey(id))

        // Do
        repository.skip(id, plannedDate)
        val actual = repository.observeHandled().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posted operation deleted EXPECT occurrence awaited again`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        val operationId = repository.post(id, plannedDate, rentOperation)
        val expected = emptySet<OccurrenceKey>()

        // Do
        operations.delete(operationId)
        val actual = repository.observeHandled().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted operation restored EXPECT occurrence handled again`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        val operationId = repository.post(id, plannedDate, rentOperation)
        operations.delete(operationId)
        val expected = setOf(rentKey(id))

        // Do
        operations.restore(operationId)
        val actual = repository.observeHandled().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence posted again after operation deleted EXPECT handled by new operation`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        val first = repository.post(id, plannedDate, rentOperation)
        operations.delete(first)
        val expected = true to setOf(rentKey(id))

        // Do
        val second = repository.post(id, plannedDate, rentOperation)
        val actual = (second != first) to repository.observeHandled().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence posted twice EXPECT conflict and only the first operation kept`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        val first = repository.post(id, plannedDate, rentOperation)
        val expected = Triple(DomainException.Conflict::class, 1, setOf(first))

        // Do
        val error = assertFailsWith<DomainException.Conflict> { repository.post(id, plannedDate, rentOperation) }
        val kept = operations.observeOperations(OperationFilter()).first()
        val actual = Triple(error::class, kept.size, kept.map { it.id }.toSet())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posted occurrence skipped EXPECT conflict and occurrence still posted`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        repository.post(id, plannedDate, rentOperation)
        val expected = DomainException.Conflict::class to setOf(rentKey(id))

        // Do
        val error = assertFailsWith<DomainException.Conflict> { repository.skip(id, plannedDate) }
        val actual = error::class to repository.observeHandled().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN skipped occurrence posted EXPECT conflict and nothing written`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        repository.skip(id, plannedDate)
        val expected = Triple(DomainException.Conflict::class, emptyList<Operation>(), setOf(rentKey(id)))

        // Do
        val error = assertFailsWith<DomainException.Conflict> { repository.post(id, plannedDate, rentOperation) }
        val actual = Triple(error::class, operations.observeOperations(OperationFilter()).first(), repository.observeHandled().first())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN skipped occurrence skipped again EXPECT it stays handled`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        repository.skip(id, plannedDate)
        val expected = setOf(rentKey(id))

        // Do
        repository.skip(id, plannedDate)
        val actual = repository.observeHandled().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation planned EXPECT one-time rule with the operation id and operation deleted`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val operationId = operations.create(rentOperation)
        val expected = Pair(
            listOf(RecurringOperationId(operationId.value) to OneTimePlan.input(rentOperation)),
            null,
        )

        // Do
        repository.plan(operationId, rentOperation)
        val actual = Pair(
            repository.observeRecurringOperations().first().map { it.id to it.toInput() },
            operations.observeOperation(operationId).first(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation with original amount and tags planned EXPECT rule without them`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val tag = tags.create(TagInput("trip", false))
        val foreign = OperationInput(
            postedDate,
            OperationDetails.Expense(AccountId(accountUuid), 150_000, null, null, Money(400_00, CurrencyCode("USD")), ConversionSource.MANUAL),
            null,
            setOf(tag),
        )
        val operationId = operations.create(foreign)
        val expected = OperationDetails.Expense(AccountId(accountUuid), 150_000, null, null)

        // Do
        repository.plan(operationId, foreign)
        val actual = repository.observeRecurringOperations().first().single().details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN restored operation planned again EXPECT the same single rule`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val operationId = operations.create(rentOperation)
        repository.plan(operationId, rentOperation)
        operations.restore(operationId)
        val expected = listOf(RecurringOperationId(operationId.value))

        // Do
        repository.plan(operationId, rentOperation)
        val actual = repository.observeRecurringOperations().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted operation planned EXPECT not found and no rule`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val operationId = operations.create(rentOperation)
        operations.delete(operationId)
        val expected = 0

        // Do
        assertFailsWith<DomainException.NotFound> { repository.plan(operationId, rentOperation) }
        val actual = repository.observeRecurringOperations().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation posted from a rule planned EXPECT conflict and nothing written`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        val operationId = repository.post(id, plannedDate, rentOperation)
        val expected = Triple(listOf(id), operationId, setOf(rentKey(id)))

        // Do
        assertFailsWith<DomainException.Conflict> { repository.plan(operationId, rentOperation) }
        val actual = Triple(
            repository.observeRecurringOperations().first().map { it.id },
            operations.observeOperation(operationId).first()?.id,
            repository.observeHandled().first(),
        )

        // Check
        assertEquals(expected, actual)
    }

    private fun everything(): List<Any> =
        database.syncQueries.allRecurringOperations().executeAsList() + database.changeLogQueries.selectAll().executeAsList()

    @Test
    fun `WHEN deleted rule restored EXPECT it observed as it was with handled occurrences and the change logged`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(weeklyWithCount, rentRef)
        repository.skip(id, plannedDate)
        val before = repository.observeRecurringOperations().first()
        repository.delete(id)
        val logged = database.changeLogQueries.selectAll().executeAsList().size
        val expected = Triple(before, setOf(rentKey(id)), listOf("RECURRING_OPERATION" to "UPDATE"))

        // Do
        repository.restore(id)
        val actual = Triple(
            repository.observeRecurringOperations().first(),
            repository.observeHandled().first(),
            database.changeLogQueries.selectAll().executeAsList().drop(logged).map { it.entity_type to it.change_type },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule restored twice EXPECT the second time writes nothing`() = runTest(dispatcher) {
        // Prepare
        accounts.create(card)
        val id = repository.create(rent)
        repository.delete(id)
        repository.restore(id)
        val expected = everything()

        // Do
        repository.restore(id)
        val actual = everything()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN unknown rule restored EXPECT NotFound`() = runTest(dispatcher) {
        // Do / Check
        assertFailsWith<DomainException.NotFound> { repository.restore(RecurringOperationId(recurringUuid)) }
    }

    @Test
    fun `WHEN rule restored after its account deleted EXPECT both back`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(card)
        val id = repository.create(rent)
        repository.delete(id)
        accounts.delete(account)
        val expected = listOf(id) to listOf(account)

        // Do
        repository.restore(id)
        val actual = repository.observeRecurringOperations().first().map { it.id } to accounts.observeAccounts().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }
}
