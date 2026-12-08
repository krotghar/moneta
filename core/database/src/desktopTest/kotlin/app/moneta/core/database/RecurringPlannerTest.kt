package app.moneta.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlRecurringOperationRepository
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPlanner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val dec1 = LocalDate(2026, 12, 1)
private val dec2 = LocalDate(2026, 12, 2)

class RecurringPlannerTest {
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
    private val repository = SqlRecurringOperationRepository(database, writer, { Uuid.random() }, dispatcher)
    private val planner = RecurringPlanner(repository, TodaySource { flowOf(dec1) })

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN an occurrence is skipped EXPECT it is missing from expected dates`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(
            AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null),
        )
        val id = repository.create(
            RecurringOperationInput(
                OperationDetails.Expense(account, 150_000, null, null),
                null,
                RecurrenceRule(dec1, null, PeriodUnit.DAY, 1),
            ),
        )
        repository.skip(id, dec2)
        val expected = listOf(dec1, LocalDate(2026, 12, 3), LocalDate(2026, 12, 4))

        // Do
        val actual = planner.observe { it.plus(DatePeriod(days = 3)) }.first().expected.map { it.date }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rules have past, today and future occurrences EXPECT only today and overdue ones awaited`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(
            AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null),
        )
        val details = OperationDetails.Expense(account, 150_000, null, null)
        repository.create(RecurringOperationInput(details, null, RecurrenceRule(LocalDate(2026, 11, 30), null, PeriodUnit.DAY, 1)))
        repository.create(RecurringOperationInput(details, null, OneTimePlan.rule(dec2)))
        val expected = listOf(LocalDate(2026, 11, 30), dec1)

        // Do
        val actual = planner.observeAwaiting().first().map { it.date }

        // Check
        assertEquals(expected, actual)
    }
}
