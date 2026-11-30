package app.moneytracker.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.repository.SqlAccountRepository
import app.moneytracker.core.database.repository.SqlRecurringOperationRepository
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.ExternalSource
import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.recurring.RecurrenceRule
import app.moneytracker.core.model.recurring.RecurringOperation
import app.moneytracker.core.model.recurring.RecurringOperationId
import app.moneytracker.core.model.recurring.RecurringOperationInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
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
private val accountUuid = Uuid.parse("00000000-0000-0000-0000-000000000011")
private val recurringUuid = Uuid.parse("00000000-0000-0000-0000-000000000071")

private val rentRef = ExternalRef(ExternalSource.ZENMONEY, "zm-reminder-1")
private val rent = RecurringOperationInput(
    details = OperationDetails.Expense(AccountId(accountUuid), 150_000, null, null),
    comment = "rent",
    rule = RecurrenceRule(LocalDate(2026, 1, 5), LocalDate(2026, 12, 5), PeriodUnit.MONTH, 1),
)

class RecurringOperationRepositoryTest {
    private val ids = ArrayDeque(listOf(accountUuid, recurringUuid))
    private val driver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { put("foreign_keys", "true") },
        MoneyTrackerDatabase.Schema,
    )
    private val database = MoneyTrackerDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = NOW
    }
    private val writer = RecordWriter(database, clock, { authorId }, dispatcher)
    private val accounts = SqlAccountRepository(database, writer, { ids.removeFirst() }, dispatcher)
    private val repository = SqlRecurringOperationRepository(database, writer, { ids.removeFirst() }, dispatcher)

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
}
