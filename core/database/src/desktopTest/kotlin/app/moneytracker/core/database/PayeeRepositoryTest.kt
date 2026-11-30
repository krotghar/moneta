package app.moneytracker.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.repository.SqlAccountRepository
import app.moneytracker.core.database.repository.SqlOperationRepository
import app.moneytracker.core.database.repository.SqlPayeeRepository
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.ExternalSource
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.payee.PayeeId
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
        MoneyTrackerDatabase.Schema,
    )
    private val database = MoneyTrackerDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = NOW
    }
    private val writer = RecordWriter(database, clock, { authorId }, dispatcher)
    private val repository = SqlPayeeRepository(database, writer, { ids.removeFirst() }, dispatcher)
    private val accounts = SqlAccountRepository(database, writer, { ids.removeFirst() }, dispatcher)
    private val operations = SqlOperationRepository(database, writer, { ids.removeFirst() }, dispatcher)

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
}
