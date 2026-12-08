package app.moneta.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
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
import app.moneta.core.model.recurring.FutureOperationConverter
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import java.util.Properties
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
private val future = LocalDate(2026, 12, 15)
private val card = AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null)

@OptIn(ExperimentalCoroutinesApi::class)
class FutureOperationConverterTest {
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
    private val accounts = SqlAccountRepository(database, writer, { Uuid.random() }, dispatcher)
    private val operations = SqlOperationRepository(database, writer, { Uuid.random() }, dispatcher)
    private val recurring = SqlRecurringOperationRepository(database, writer, { Uuid.random() }, dispatcher)
    private val day = MutableStateFlow(today)
    private val converter = FutureOperationConverter(operations, recurring, TodaySource { day })

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN operations dated before, on and after today EXPECT only the future one becomes a one-time rule`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(card)
        val pastOne = operations.create(OperationInput(past, OperationDetails.Expense(account, 1_000, null, null), null, emptySet()))
        val todayOne = operations.create(OperationInput(today, OperationDetails.Expense(account, 2_000, null, null), null, emptySet()))
        val futureInput = OperationInput(future, OperationDetails.Income(account, 3_000, null, null), "salary", emptySet())
        val futureOne = operations.create(futureInput)
        val expected = Pair(
            listOf(RecurringOperationId(futureOne.value) to OneTimePlan.input(futureInput).rule),
            setOf(pastOne, todayOne),
        )

        // Do
        backgroundScope.launch { converter.run() }
        runCurrent()
        val actual = Pair(
            recurring.observeRecurringOperations().first().map { it.id to it.rule },
            operations.observeOperations().first().map { it.id }.toSet(),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN converter runs again on the same data EXPECT still one rule per operation`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(card)
        val futureOne = operations.create(OperationInput(future, OperationDetails.Expense(account, 3_000, null, null), null, emptySet()))
        backgroundScope.launch { converter.run() }
        runCurrent()
        val expected = listOf(RecurringOperationId(futureOne.value))

        // Do
        backgroundScope.launch { converter.run() }
        runCurrent()
        val actual = recurring.observeRecurringOperations().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation posted from a rule is dated after today EXPECT it stays an operation`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(card)
        val details = OperationDetails.Expense(account, 3_000, null, null)
        val rule = recurring.create(RecurringOperationInput(details, null, RecurrenceRule(past, null, PeriodUnit.MONTH, 1)))
        val posted = recurring.post(rule, past, OperationInput(future, details, null, emptySet()))
        val expected = listOf(posted)

        // Do
        backgroundScope.launch { converter.run() }
        runCurrent()
        val actual = operations.observeOperations().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the day changes EXPECT an operation dated tomorrow is not converted afterwards`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(card)
        backgroundScope.launch { converter.run() }
        runCurrent()
        day.value = future
        runCurrent()
        val created = operations.create(OperationInput(future, OperationDetails.Expense(account, 3_000, null, null), null, emptySet()))
        val expected = Pair(listOf(created), 0)

        // Do
        runCurrent()
        val actual = Pair(operations.observeOperations().first().map { it.id }, recurring.observeRecurringOperations().first().size)

        // Check
        assertEquals(expected, actual)
    }
}
