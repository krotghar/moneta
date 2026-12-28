package app.moneta.core.database

import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlOperationRepository
import app.moneta.core.database.repository.SqlPayeeRepository
import app.moneta.core.database.repository.SqlRecurringOperationRepository
import app.moneta.core.database.repository.payeeInsteadOf
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.IdGenerator
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.payee.PayeeUnmerge
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))

private val payeeUuid = Uuid.parse("00000000-0000-0000-0000-000000000041")
private val accountUuid = Uuid.parse("00000000-0000-0000-0000-000000000011")
private val operationUuid = Uuid.parse("00000000-0000-0000-0000-000000000021")

private val shopRef = ExternalRef(ExternalSource.ZENMONEY, "zm-payee-1")
private val wallet = AccountInput(
    "Wallet", AccountType.CASH, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null,
)

class PayeeRepositoryTest {
    private val ids = ArrayDeque(listOf(payeeUuid, accountUuid, operationUuid))
    private val driver = newTestDriver()
    private val database = MonetaDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private var now = NOW
    private val clock = object : Clock {
        override fun now() = now
    }
    private val writer = RecordWriter(database, clock, { authorId }, dispatcher)
    private var counter = 1_000L
    private val nextId = IdGenerator { ids.removeFirstOrNull() ?: Uuid.fromLongs(0, counter++) }
    private val repository = SqlPayeeRepository(database, writer, nextId, dispatcher)
    private val accounts = SqlAccountRepository(database, writer, nextId, dispatcher)
    private val operations = SqlOperationRepository(database, writer, nextId, dispatcher)
    private val recurring = SqlRecurringOperationRepository(database, writer, nextId, dispatcher)

    /** A duplicate and the payee it goes into; the duplicate has an expense, a debt and a monthly rule. */
    private class Duplicates(
        val from: PayeeId,
        val into: PayeeId,
        val expense: OperationId,
        val debt: OperationId,
        val rule: RecurringOperationId,
    )

    private suspend fun duplicates(fromRef: ExternalRef? = null, intoRef: ExternalRef? = null): Duplicates {
        ids.clear()
        val from = repository.create("Yerevan City", fromRef)
        val into = repository.create("Ереван Сити", intoRef)
        val accountId = accounts.create(wallet)
        val day = LocalDate(2026, 3, 1)
        val expense = operations.create(OperationInput(day, OperationDetails.Expense(accountId, 1_000, null, from), null, emptySet()))
        val debt = operations.create(OperationInput(day, OperationDetails.Debt(accountId, 500, DebtDirection.GIVEN, from), null, emptySet()))
        val rule = recurring.create(
            RecurringOperationInput(
                OperationDetails.Expense(accountId, 2_000, null, from),
                null,
                RecurrenceRule(day, null, PeriodUnit.MONTH, 1, monthDay = 1),
            ),
        )
        return Duplicates(from, into, expense, debt, rule)
    }

    private fun payeeIdOf(details: OperationDetails): PayeeId? = when (details) {
        is OperationDetails.Expense -> details.payeeId
        is OperationDetails.Debt -> details.counterpartyId
        else -> null
    }

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN payee searched by name in different case EXPECT found`() = runTest(dispatcher) {
        // Prepare
        val expected = PayeeId(payeeUuid)
        repository.create("Магазин")

        // Do
        val actual = repository.findByName("МАГАЗИН")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN used payee deleted EXPECT Conflict`() = runTest(dispatcher) {
        // Prepare
        val payeeId = repository.create("Магазин")
        val accountId = accounts.create(wallet)
        operations.create(
            OperationInput(
                LocalDate(2026, 3, 1),
                OperationDetails.Expense(accountId, 1_000, null, payeeId),
                null,
                emptySet(),
            ),
        )

        // Do / Check
        assertFailsWith<DomainException.Conflict> { repository.delete(payeeId) }
    }

    @Test
    fun `WHEN payee deleted EXPECT findByExternalRef still returns it with deletedAt`() = runTest(dispatcher) {
        // Prepare
        val expected = NOW
        val id = repository.create("Магазин", shopRef)

        // Do
        repository.delete(id)
        val actual = repository.findByExternalRef(shopRef)?.meta?.deletedAt

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payees observed EXPECT names ordered case-insensitively`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf("арбуз", "Борщ", "вода")
        repository.create("вода")
        repository.create("Борщ")
        repository.create("арбуз")

        // Do
        val actual = repository.observePayees().first().map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee merged EXPECT its operations, debts and rules moved and it gone`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        val expected = Triple(listOf(d.into, d.into), listOf(d.into), listOf("Ереван Сити"))

        // Do
        repository.merge(d.from, d.into)
        val actual = Triple(
            operations.observeOperations().first().map { payeeIdOf(it.details) },
            recurring.observeRecurringOperations().first().map { (it.details as OperationDetails.Expense).payeeId },
            repository.observePayees().first().map { it.name },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee with deleted rows merged EXPECT every row moved and in change log, the deleted payee too`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        operations.delete(d.expense)
        recurring.delete(d.rule)
        val before = database.changeLogQueries.selectAll().executeAsList().size
        val into = d.into.value.toString()
        val expected = listOf(into, into, into) to setOf(
            Triple("OPERATION", d.expense.value.toString(), "UPDATE"),
            Triple("OPERATION", d.debt.value.toString(), "UPDATE"),
            Triple("RECURRING_OPERATION", d.rule.value.toString(), "UPDATE"),
            Triple("PAYEE", d.from.value.toString(), "DELETE"),
        )

        // Do
        repository.merge(d.from, d.into)
        val actual = payeeKeysOf(listOf(d.expense, d.debt)) + payeeKeyOf(d.rule) to changesAfter(before).toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted operation of a merged payee restored EXPECT it with the payee merged into`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        operations.delete(d.expense)
        val expected = d.into

        // Do
        repository.merge(d.from, d.into)
        operations.restore(d.expense)
        val actual = operations.observeOperations().first().first { it.id == d.expense }.details.let(::payeeIdOf)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN imported payee merged into one without a key EXPECT the key found on the payee merged into`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates(fromRef = shopRef)
        val expected = d.into

        // Do
        repository.merge(d.from, d.into)
        val actual = repository.findByExternalRef(shopRef)?.id

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN imported payee merged into one with its own key EXPECT both keys kept where they were`() = runTest(dispatcher) {
        // Prepare
        val intoRef = ExternalRef(ExternalSource.ZENMONEY, "zm-payee-2")
        val d = duplicates(fromRef = shopRef, intoRef = intoRef)
        val expected = d.from to d.into

        // Do
        repository.merge(d.from, d.into)
        val actual = repository.findByExternalRef(shopRef)?.id to repository.findByExternalRef(intoRef)?.id

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee merged into itself EXPECT InvalidInput`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create("Магазин")

        // Do / Check
        assertFailsWith<DomainException.InvalidInput> { repository.merge(id, id) }
    }

    /** Every payee, operation and rule, deleted ones too, and the change log. */
    private fun everything(): List<Any> = with(database) {
        syncQueries.allPayees().executeAsList() + syncQueries.allOperations().executeAsList() +
            syncQueries.allRecurringOperations().executeAsList() + changeLogQueries.selectAll().executeAsList()
    }

    private fun payeeKeysOf(operationIds: List<OperationId>): List<String?> =
        operationIds.map { database.syncQueries.operationById(it.value.toString()).executeAsOne().payee_id }

    private fun payeeKeyOf(rule: RecurringOperationId): String? =
        database.syncQueries.recurringOperationById(rule.value.toString()).executeAsOne().payee_id

    /** Payees, operations and rules, deleted ones too, without the time of their last change. */
    private fun rows(): List<Any> = with(database.syncQueries) {
        allPayees().executeAsList().map { it.copy(updated_at = 0) } +
            allOperations().executeAsList().map { it.copy(updated_at = 0) } +
            allRecurringOperations().executeAsList().map { it.copy(updated_at = 0) }
    }

    private fun changesAfter(count: Int) = database.changeLogQueries.selectAll().executeAsList().drop(count)
        .map { Triple(it.entity_type, it.entity_id, it.change_type) }

    @Test
    fun `WHEN deleted payee restored EXPECT it observed with same id, meta and import key and the change logged`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create("Магазин", shopRef)
        val before = repository.observePayees().first()
        repository.delete(id)
        val logged = database.changeLogQueries.selectAll().executeAsList().size
        val expected = before to listOf(Triple("PAYEE", id.value.toString(), "UPDATE"))

        // Do
        repository.restore(id)
        val actual = repository.observePayees().first() to changesAfter(logged)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee restored twice EXPECT the second time writes nothing`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create("Магазин")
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
    fun `WHEN unknown payee restored EXPECT NotFound`() = runTest(dispatcher) {
        // Do / Check
        assertFailsWith<DomainException.NotFound> { repository.restore(PayeeId(payeeUuid)) }
    }

    @Test
    fun `WHEN payee restored after a new one took its name EXPECT NameTaken and nothing written`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create("Магазин", shopRef)
        repository.delete(id)
        repository.create(" МАГАЗИН ")
        val expected = "Магазин" to everything()

        // Do
        val error = assertFailsWith<DomainException.NameTaken> { repository.restore(id) }
        val actual = error.name to everything()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merge taken back EXPECT live and deleted operations, rules and import key returned`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates(fromRef = shopRef)
        operations.delete(d.debt)
        recurring.delete(d.rule)
        fun state() = listOf(
            database.syncQueries.allPayees().executeAsList(),
            database.syncQueries.allOperations().executeAsList(),
            database.syncQueries.allRecurringOperations().executeAsList(),
        )
        val expected = state() to PayeeUnmerge(returned = 3, skipped = 0)

        // Do
        val result = repository.unmerge(repository.merge(d.from, d.into))
        val actual = state() to result

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merge with deleted rows taken back EXPECT every row returned and in change log, the payee merged into first`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates(fromRef = shopRef)
        operations.delete(d.expense)
        recurring.delete(d.rule)
        val merge = repository.merge(d.from, d.into)
        val logged = database.changeLogQueries.selectAll().executeAsList().size
        val from = d.from.value.toString()
        val log = listOf(
            Triple("PAYEE", d.into.value.toString(), "UPDATE"),
            Triple("PAYEE", from, "UPDATE"),
            Triple("OPERATION", d.expense.value.toString(), "UPDATE"),
            Triple("OPERATION", d.debt.value.toString(), "UPDATE"),
            Triple("RECURRING_OPERATION", d.rule.value.toString(), "UPDATE"),
        )
        val expected = Triple(listOf(from, from, from), log.take(2), log.toSet())

        // Do
        repository.unmerge(merge)
        val changes = changesAfter(logged)
        val actual = Triple(payeeKeysOf(listOf(d.expense, d.debt)) + payeeKeyOf(d.rule), changes.take(2), changes.toSet())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merge taken back after an operation got another payee EXPECT it left alone and counted`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        val merge = repository.merge(d.from, d.into)
        val other = repository.create("Другой")
        operations.change(setOf(d.expense)) {
            OperationInput(it.date, (it.details as OperationDetails.Expense).copy(payeeId = other), it.comment, it.tagIds)
        }
        val expected = PayeeUnmerge(returned = 2, skipped = 1) to listOf(other, d.from).map { it.value.toString() }

        // Do
        val result = repository.unmerge(merge)
        val actual = result to payeeKeysOf(listOf(d.expense, d.debt))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merge taken back after an amount changed EXPECT the amount kept and the payee returned`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        val merge = repository.merge(d.from, d.into)
        operations.change(setOf(d.expense)) {
            OperationInput(it.date, (it.details as OperationDetails.Expense).copy(amountMinor = 7_777), "new", it.tagIds)
        }
        val expected = Triple(7_777L, "new", d.from)

        // Do
        repository.unmerge(merge)
        val operation = operations.observeOperation(d.expense).first()!!
        val actual = Triple((operation.details as OperationDetails.Expense).amountMinor, operation.comment, payeeIdOf(operation.details))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merge taken back EXPECT operations the payee merged into had and got since stay with it`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        val account = accounts.observeAccounts().first().single().id
        val input = OperationInput(LocalDate(2026, 3, 2), OperationDetails.Expense(account, 300, null, d.into), null, emptySet())
        val own = operations.create(input)
        val merge = repository.merge(d.from, d.into)
        val added = operations.create(input)
        val expected = listOf(d.into, d.into).map { it.value.toString() }

        // Do
        repository.unmerge(merge)
        val actual = payeeKeysOf(listOf(own, added))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merge taken back after the payee was merged further EXPECT rows and key left there`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates(fromRef = shopRef)
        val merge = repository.merge(d.from, d.into)
        val third = repository.create("Третий")
        repository.merge(d.into, third)
        val expected = Triple(PayeeUnmerge(returned = 0, skipped = 3), third, setOf(d.from, third))

        // Do
        val result = repository.unmerge(merge)
        val actual = Triple(result, repository.findByExternalRef(shopRef)?.id, repository.observePayees().first().map { it.id }.toSet())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merge taken back after a new payee took the name EXPECT NameTaken and nothing written`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates(fromRef = shopRef)
        val merge = repository.merge(d.from, d.into)
        repository.create("yerevan city")
        val expected = "Yerevan City" to everything()

        // Do
        val error = assertFailsWith<DomainException.NameTaken> { repository.unmerge(merge) }
        val actual = error.name to everything()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merge taken back after the payee merged into took the name EXPECT NameTaken and nothing written`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        val merge = repository.merge(d.from, d.into)
        repository.rename(d.into, "Yerevan City")
        val expected = everything()

        // Do
        assertFailsWith<DomainException.NameTaken> { repository.unmerge(merge) }
        val actual = everything()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payees of one name merged in a row and taken back in reverse EXPECT all of them live again`() = runTest(dispatcher) {
        // Prepare
        ids.clear()
        val into = repository.create("Кафе")
        val duplicates = listOf(repository.create("кафе"), repository.create("КАФЕ"))
        val merges = duplicates.map { repository.merge(it, into) }
        val expected = (duplicates + into).toSet()

        // Do
        merges.reversed().forEach { repository.unmerge(it) }
        val actual = repository.observePayees().first().map { it.id }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merge taken back twice EXPECT the second time writes nothing`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates(fromRef = shopRef)
        val merge = repository.merge(d.from, d.into)
        repository.unmerge(merge)
        val expected = PayeeUnmerge(returned = 0, skipped = 0) to everything()

        // Do
        val result = repository.unmerge(merge)
        val actual = result to everything()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merge taken back after the payee merged into was deleted EXPECT rows and key returned`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates(fromRef = shopRef)
        operations.delete(d.expense)
        operations.delete(d.debt)
        recurring.delete(d.rule)
        val merge = repository.merge(d.from, d.into)
        repository.delete(d.into)
        val from = d.from.value.toString()
        val expected = listOf(PayeeUnmerge(returned = 3, skipped = 0), listOf(from, from, from), listOf(d.from), d.from, null)

        // Do
        val result = repository.unmerge(merge)
        val actual = listOf(
            result,
            payeeKeysOf(listOf(d.expense, d.debt)) + payeeKeyOf(d.rule),
            repository.observePayees().first().map { it.id },
            repository.findByExternalRef(shopRef)?.id,
            database.payeeQueries.selectExternal(d.into.value.toString()).executeAsOne().external_id,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a chain of merges taken back in reverse EXPECT everything as it was`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates(fromRef = shopRef)
        val third = repository.create("Третий")
        val account = accounts.observeAccounts().first().single().id
        listOf(d.into, third).forEach { payee ->
            operations.create(OperationInput(LocalDate(2026, 3, 2), OperationDetails.Expense(account, 300, null, payee), null, emptySet()))
        }
        val expected = rows()
        val merges = listOf(repository.merge(d.from, d.into), repository.merge(d.into, third))

        // Do
        merges.reversed().forEach { repository.unmerge(it) }
        val actual = rows()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee restored or merge taken back later EXPECT the time of the change on every written row`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates(fromRef = shopRef)
        val merge = repository.merge(d.from, d.into)
        val deleted = repository.create("Удалённый")
        repository.delete(deleted)
        val later = NOW + 1.hours
        val expected = List(6) { later.toEpochMilliseconds() }

        // Do
        now = later
        repository.unmerge(merge)
        repository.restore(deleted)
        val actual = with(database.syncQueries) {
            listOf(d.from, d.into, deleted).map { payeeById(it.value.toString()).executeAsOne().updated_at } +
                listOf(d.expense, d.debt).map { operationById(it.value.toString()).executeAsOne().updated_at } +
                recurringOperationById(d.rule.value.toString()).executeAsOne().updated_at
        }

        // Check
        assertEquals(expected, actual)
    }

    /** As after a sync: another device deleted the payee without knowing of its operations. */
    private fun deletedElsewhere(id: PayeeId) =
        database.payeeQueries.softDelete(now.toEpochMilliseconds(), now.toEpochMilliseconds(), id.value.toString())

    private suspend fun shown(): List<Pair<PayeeId, Instant?>> = repository.observePayees().first().map { it.id to it.meta.deletedAt }

    @Test
    fun `WHEN deleted payee has a live operation EXPECT it alive until the operation is deleted`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        operations.delete(d.debt)
        recurring.delete(d.rule)
        deletedElsewhere(d.from)
        val expected = setOf(d.from to null, d.into to null) to setOf(d.into to null)

        // Do
        val before = shown().toSet()
        operations.delete(d.expense)
        val actual = before to shown().toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted payee has a live rule EXPECT it alive until the rule is deleted`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        operations.delete(d.expense)
        operations.delete(d.debt)
        deletedElsewhere(d.from)
        val expected = setOf(d.from to null, d.into to null) to setOf(d.into to null)

        // Do
        val before = shown().toSet()
        recurring.delete(d.rule)
        val actual = before to shown().toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payees change EXPECT every list without the merged or deleted one, and none for an operation`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        val unused = repository.create("Unused")
        val account = accounts.observeAccounts().first().single().id
        val seen = mutableListOf<Set<PayeeId>>()
        backgroundScope.launch { repository.observePayees().collect { list -> seen += list.map { it.id }.toSet() } }
        runCurrent()
        val expected = listOf(setOf(d.from, d.into, unused), setOf(d.into, unused), setOf(d.into))

        // Do
        operations.create(OperationInput(LocalDate(2026, 3, 2), OperationDetails.Expense(account, 5, null, d.into), null, emptySet()))
        runCurrent()
        repository.merge(d.from, d.into)
        runCurrent()
        repository.delete(unused)
        runCurrent()

        // Check
        assertEquals(expected, seen)
    }

    @Test
    fun `WHEN deleted payee with operations renamed EXPECT the name and the change logged`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        deletedElsewhere(d.from)
        val before = database.changeLogQueries.selectAll().executeAsList().size
        val expected = "Yerevan City 2" to listOf("PAYEE" to d.from.value.toString())

        // Do
        repository.rename(d.from, "Yerevan City 2")
        val actual = repository.observePayees().first().single { it.id == d.from }.name to
            database.changeLogQueries.selectAll().executeAsList().drop(before).map { it.entity_type to it.entity_id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted payee with operations deleted again EXPECT Conflict`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        deletedElsewhere(d.from)

        // Do & Check
        assertFailsWith<DomainException.Conflict> { repository.delete(d.from) }
    }

    @Test
    fun `WHEN deleted payee with operations merged again and taken back EXPECT all rows moved and returned`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        deletedElsewhere(d.from)
        val from = d.from.value.toString()
        val into = d.into.value.toString()
        val expected = listOf(listOf(into, into, into), setOf(d.into), listOf(from, from, from), setOf(d.from, d.into))

        // Do
        val merge = repository.merge(d.from, d.into)
        val merged = listOf(rowsPayees(d), shown().map { it.first }.toSet())
        repository.unmerge(merge)
        val actual = merged + listOf(rowsPayees(d), shown().map { it.first }.toSet())

        // Check
        assertEquals(expected, actual)
    }

    private fun rowsPayees(d: Duplicates) = payeeKeysOf(listOf(d.expense, d.debt)) + payeeKeyOf(d.rule)

    @Test
    fun `WHEN deletion or merge taken back after an operation came to the payee EXPECT it not taken for its own namesake`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        val account = accounts.observeAccounts().first().single().id
        val lonely = repository.create("Lonely")
        val merge = repository.merge(d.from, d.into)
        repository.delete(lonely)
        listOf(d.from, lonely).forEach { payee ->
            val id = operations.create(OperationInput(LocalDate(2026, 3, 2), OperationDetails.Expense(account, 5, null, d.into), null, emptySet()))
            database.payeeQueries.reassignOperation(payee.value.toString(), 1, id.value.toString())
        }
        val expected = listOf<Long?>(null, null)

        // Do
        repository.restore(lonely)
        repository.unmerge(merge)
        val actual = listOf(d.from, lonely).map {
            database.payeeQueries.selectByIdIncludingDeleted(it.value.toString()).executeAsOne().deleted_at
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN name of a deleted payee with operations searched EXPECT that payee, so no second one is made`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        deletedElsewhere(d.from)
        val expected = d.from

        // Do
        val actual = repository.findByName("yerevan city")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN imported deleted payee found by key EXPECT it alive only with operations`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates(fromRef = shopRef)
        deletedElsewhere(d.from)
        val expected = listOf(null, now)

        // Do
        val used = repository.findByExternalRef(shopRef)?.meta?.deletedAt
        operations.delete(d.expense)
        operations.delete(d.debt)
        recurring.delete(d.rule)
        val actual = listOf(used, repository.findByExternalRef(shopRef)?.meta?.deletedAt)

        // Check
        assertEquals(expected, actual)
    }

    /** The only operation and the only rule of a payee deleted, then the payee itself. */
    private suspend fun allGone(): Duplicates {
        val d = duplicates()
        operations.delete(d.expense)
        operations.delete(d.debt)
        recurring.delete(d.rule)
        repository.delete(d.from)
        return d
    }

    @Test
    fun `WHEN operation or rule of a payee deleted since restored EXPECT the payee back with it`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf(true, true)

        // Do
        val withOperation = allGone().also { operations.restore(it.expense) }
        val first = withOperation.from in shown().map { it.first }
        operations.delete(withOperation.expense)
        recurring.restore(withOperation.rule)
        val actual = listOf(first, withOperation.from in shown().map { it.first })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations deleted in bulk restored after their payee was deleted EXPECT the payee back with them`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        recurring.delete(d.rule)
        val deleted = operations.deleteAll(setOf(d.expense, d.debt))
        repository.delete(d.from)
        val expected = setOf(d.expense, d.debt) to setOf(d.from, d.into)

        // Do
        val restored = operations.restoreAll(deleted)
        val actual = restored to shown().map { it.first }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations and rule restored after a new payee took the name EXPECT them with the new one`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        recurring.delete(d.rule)
        operations.delete(d.debt)
        val deleted = operations.deleteAll(setOf(d.expense))
        repository.delete(d.from)
        val namesake = repository.create("yerevan city")
        val key = namesake.value.toString()
        val expected = listOf(key, key, key) to setOf(d.into, namesake)

        // Do
        operations.restoreAll(deleted)
        operations.restore(d.debt)
        recurring.restore(d.rule)
        val actual = rowsPayees(d) to shown().map { it.first }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted payee with operations has a new namesake EXPECT the new one found, first in the list and given operations`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        operations.delete(d.debt)
        deletedElsewhere(d.from)
        val gone = repository.create("Yerevan City")
        operations.create(
            OperationInput(LocalDate(2026, 3, 2), OperationDetails.Expense(accounts.observeAccounts().first().single().id, 5, null, gone), null, emptySet()),
        ).let { operations.delete(it) }
        repository.delete(gone)
        now += 1.hours
        val namesake = repository.create("Yerevan City")
        val expected = listOf(namesake, listOf(namesake, d.from), namesake)

        // Do
        val found = repository.findByName("yerevan city")
        val listed = repository.observePayees().first().filter { it.name == "Yerevan City" }.map { it.id }
        val restored = database.payeeInsteadOf(gone.value.toString())
        val actual = listOf(found, listed, restored?.let { PayeeId(Uuid.parse(it)) })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation or rule written with a payee merged or deleted meanwhile EXPECT PayeeGone and it still gone`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        repository.merge(d.from, d.into)
        val account = accounts.observeAccounts().first().single().id
        val details = OperationDetails.Expense(account, 5, null, d.from)
        val day = LocalDate(2026, 3, 2)
        val ruleInput = RecurringOperationInput(details, null, RecurrenceRule(day, null, PeriodUnit.MONTH, 1, monthDay = 1))
        val expected = List(4) { true } to listOf(d.into)

        // Do
        val refused = listOf<suspend () -> Unit>(
            { operations.create(OperationInput(day, details, null, emptySet())) },
            { operations.update(d.expense, OperationInput(day, details, null, emptySet())) },
            { recurring.create(ruleInput) },
            { recurring.update(d.rule, ruleInput) },
        ).map { write -> runCatching { write() }.exceptionOrNull() is DomainException.PayeeGone }
        val actual = refused to repository.observePayees().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee merged into a deleted one with operations EXPECT it alive for good`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        deletedElsewhere(d.from)
        val expected = listOf(d.from)

        // Do
        repository.merge(d.into, d.from)
        operations.delete(d.expense)
        operations.delete(d.debt)
        recurring.delete(d.rule)
        val actual = repository.observePayees().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee merged into a deleted one with operations and taken back EXPECT every row as it was`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates(intoRef = shopRef)
        deletedElsewhere(d.from)
        now += 1.hours
        suspend fun state() = rowsPayees(d) to listOf(d.from, d.into).map {
            database.payeeQueries.selectByIdIncludingDeleted(it.value.toString()).executeAsOne().run { Triple(name, external_id, deleted_at) }
        }
        val expected = state()

        // Do
        repository.unmerge(repository.merge(d.into, d.from))
        val actual = state()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN change of payee undone after the old one was merged EXPECT it back, a new namesake instead of it`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        val account = accounts.observeAccounts().first().single().id
        fun details(payee: PayeeId) = OperationDetails.Expense(account, 1_000, null, payee)
        val day = LocalDate(2026, 3, 1)
        val rule = RecurringOperationInput(details(d.from), null, RecurrenceRule(day, null, PeriodUnit.MONTH, 1, monthDay = 1))
        operations.update(d.expense, OperationInput(day, details(d.into), null, emptySet()))
        recurring.update(d.rule, rule.copy(details = details(d.into)))
        repository.merge(d.from, d.into)
        suspend fun undo(): List<String?> {
            operations.change(setOf(d.expense), putBack = true) { OperationInput(day, details(d.from), null, emptySet()) }
            recurring.update(d.rule, rule, putBack = true)
            return payeeKeysOf(listOf(d.expense)) + payeeKeyOf(d.rule)
        }

        // Do
        val same = undo()
        repository.merge(d.from, d.into)
        val namesake = repository.create("Yerevan City")
        val actual = listOf(same, undo())
        val expected = listOf(d.from, namesake).map { payee -> List(2) { payee.value.toString() } }

        // Check
        assertEquals(expected, actual)
    }
}
