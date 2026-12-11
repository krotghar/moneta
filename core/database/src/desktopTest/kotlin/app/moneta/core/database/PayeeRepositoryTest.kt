package app.moneta.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlOperationRepository
import app.moneta.core.database.repository.SqlPayeeRepository
import app.moneta.core.database.repository.SqlRecurringOperationRepository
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
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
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
    private val driver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { put("foreign_keys", "true") },
        MonetaDatabase.Schema,
    )
    private val database = MonetaDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = NOW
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
    fun `WHEN payee merged EXPECT every moved row and the deleted payee in change log`() = runTest(dispatcher) {
        // Prepare
        val d = duplicates()
        val before = database.changeLogQueries.selectAll().executeAsList().size
        val expected = setOf(
            Triple("OPERATION", d.expense.value.toString(), "UPDATE"),
            Triple("OPERATION", d.debt.value.toString(), "UPDATE"),
            Triple("RECURRING_OPERATION", d.rule.value.toString(), "UPDATE"),
            Triple("PAYEE", d.from.value.toString(), "DELETE"),
        )

        // Do
        repository.merge(d.from, d.into)
        val actual = database.changeLogQueries.selectAll().executeAsList().drop(before)
            .map { Triple(it.entity_type, it.entity_id, it.change_type) }.toSet()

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
}
