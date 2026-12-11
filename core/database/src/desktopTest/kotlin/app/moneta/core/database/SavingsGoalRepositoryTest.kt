package app.moneta.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlSavingsGoalRepository
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val AMD = CurrencyCode("AMD")
private val dec1 = LocalDate(2026, 12, 1)
private val savingsInput = AccountInput("Savings", AccountType.DEPOSIT, AMD, false, false, 0, dec1, null)
private val cardInput = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, dec1, null)
private val trip = SavingsGoalInput("Отпуск", 150_000_000, LocalDate(2027, 6, 1))
private val repair = SavingsGoalInput("Ремонт", 300_000_000, null)
private val operation = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000031"))

class SavingsGoalRepositoryTest {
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
    private val goals = SqlSavingsGoalRepository(database, writer, { Uuid.random() }, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN two goals created EXPECT both on the account in creation order`() = runTest(dispatcher) {
        // Prepare
        val savings = accounts.create(savingsInput)
        val expected = listOf("Отпуск" to 0, "Ремонт" to 1)

        // Do
        goals.create(savings, trip)
        goals.create(savings, repair)
        val actual = goals.observeGoals().first().sortedBy { it.sortOrder }.map { it.name to it.sortOrder }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal created on a budget account EXPECT rejected`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(cardInput)

        // Do
        val actual = assertFailsWith<DomainException.InvalidInput> { goals.create(card, trip) }

        // Check
        assertEquals("Goals belong to accounts outside the budget", actual.message)
    }

    @Test
    fun `WHEN operation linked to another goal EXPECT one alive link to the new goal`() = runTest(dispatcher) {
        // Prepare
        val savings = accounts.create(savingsInput)
        val tripId = goals.create(savings, trip)
        val repairId = goals.create(savings, repair)
        goals.link(operation, dec1, tripId)
        val expected = listOf(repairId)

        // Do
        goals.link(operation, dec1, repairId)
        val actual = goals.observeMoves().first().filter { it.operationId == operation }.map { it.goalId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation unlinked EXPECT no goal for it`() = runTest(dispatcher) {
        // Prepare
        val savings = accounts.create(savingsInput)
        val tripId = goals.create(savings, trip)
        goals.link(operation, dec1, tripId)
        val expected: SavingsGoalId? = null

        // Do
        goals.link(operation, dec1, null)
        val actual = goals.goalOf(operation)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN hand moves between goals EXPECT signed amounts of one date`() = runTest(dispatcher) {
        // Prepare
        val savings = accounts.create(savingsInput)
        val tripId = goals.create(savings, trip)
        val repairId = goals.create(savings, repair)
        val expected = setOf(Triple(tripId, 5_000_000L, dec1), Triple(repairId, -5_000_000L, dec1))

        // Do
        goals.move(dec1, mapOf(tripId to 5_000_000, repairId to -5_000_000))
        val actual = goals.observeMoves().first().map { Triple(it.goalId, it.amountMinor, it.date) }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal with moves deleted EXPECT conflict`() = runTest(dispatcher) {
        // Prepare
        val savings = accounts.create(savingsInput)
        val tripId = goals.create(savings, trip)
        goals.move(dec1, mapOf(tripId to 100))

        // Do
        val actual = runCatching { goals.delete(tripId) }.exceptionOrNull()

        // Check
        assertEquals(DomainException.Conflict::class, actual?.let { it::class })
    }

    @Test
    fun `WHEN account goal adopted EXPECT goal envelope with old amount and date and the account goal cleared`() = runTest(dispatcher) {
        // Prepare
        val savings = accounts.create(savingsInput)
        accounts.updatePlanning(savings, AccountGoal(300_000_000, LocalDate(2027, 6, 15)), null)
        val expected = Triple(
            listOf(Triple(SqlSavingsGoalRepository.ADOPTED_NAME, 300_000_000L, LocalDate(2027, 6, 15))),
            null as AccountGoal?,
            emptyList<Long?>(),
        )

        // Do
        goals.adoptAccountGoal(savings)
        val actual = Triple(
            goals.observeGoals().first().map { Triple(it.name, it.targetMinor, it.targetDate) },
            accounts.observeAccounts().first().single().goal,
            goals.observeMoves().first().map { it.amountMinor },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account goal adopted twice EXPECT one goal with the id derived from the account`() = runTest(dispatcher) {
        // Prepare
        val savings = accounts.create(savingsInput)
        accounts.updatePlanning(savings, AccountGoal(300_000_000, null), null)
        goals.adoptAccountGoal(savings)
        accounts.updatePlanning(savings, AccountGoal(400_000_000, null), null)
        val expected = listOf(SqlSavingsGoalRepository.adoptedGoalId(savings) to 400_000_000L)

        // Do
        goals.adoptAccountGoal(savings)
        val actual = goals.observeGoals().first().map { it.id.value to it.targetMinor }

        // Check
        assertEquals(expected, actual)
    }
}
