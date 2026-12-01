package app.moneytracker.feature.operations.deletion

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.OperationRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 11, 30)
private val cardInput = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, day, null)

@OptIn(ExperimentalCoroutinesApi::class)
class RepositoryOperationDeletionTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@RepositoryOperationDeletionTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MoneyTrackerDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val accounts = application.koin.get<AccountRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val deletion = RepositoryOperationDeletion(operations, CoroutineScope(SupervisorJob() + dispatcher))
    private var card: AccountId? = null

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        application.close()
    }

    private suspend fun createOperation(amount: Long): OperationId {
        val account = card ?: accounts.create(cardInput).also { card = it }
        return operations.create(OperationInput(day, OperationDetails.Expense(account, amount, null, null), null, emptySet()))
    }

    private suspend fun stored(id: OperationId) = operations.observeOperation(id).first()

    @Test
    fun `WHEN operation deleted EXPECT it pending and removed from the repository`() = runTest(dispatcher) {
        // Prepare
        val id = createOperation(1_000)
        val expected = id to false

        // Do
        deletion.delete(id)
        advanceUntilIdle()
        val actual = deletion.pending.value to (stored(id) != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deletion undone EXPECT operation restored and nothing pending`() = runTest(dispatcher) {
        // Prepare
        val id = createOperation(1_000)
        val expected = null to true
        deletion.delete(id)
        advanceUntilIdle()

        // Do
        deletion.undo(id)
        advanceUntilIdle()
        val actual = deletion.pending.value to (stored(id) != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deletion settled EXPECT nothing pending and operation stays removed`() = runTest(dispatcher) {
        // Prepare
        val id = createOperation(1_000)
        val expected = null to false
        deletion.delete(id)
        advanceUntilIdle()

        // Do
        deletion.settle(id)
        advanceUntilIdle()
        val actual = deletion.pending.value to (stored(id) != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN second operation deleted EXPECT second pending and both removed`() = runTest(dispatcher) {
        // Prepare
        val first = createOperation(1_000)
        val second = createOperation(2_000)
        val expected = Triple(second, false, false)

        // Do
        deletion.delete(first)
        deletion.delete(second)
        advanceUntilIdle()
        val actual = Triple(deletion.pending.value, stored(first) != null, stored(second) != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN first deletion undone after second started EXPECT second still pending`() = runTest(dispatcher) {
        // Prepare
        val first = createOperation(1_000)
        val second = createOperation(2_000)
        deletion.delete(first)
        deletion.delete(second)
        advanceUntilIdle()

        // Do
        deletion.undo(first)
        advanceUntilIdle()

        // Check
        assertEquals(second, deletion.pending.value)
    }

    @Test
    fun `WHEN restore refused because the account was deleted EXPECT message instead of a crash`() = runTest(dispatcher) {
        // Prepare
        val id = createOperation(1_000)
        deletion.delete(id)
        advanceUntilIdle()
        accounts.delete(requireNotNull(card))
        advanceUntilIdle()
        val expected = "Не удалось вернуть операцию"

        // Do
        deletion.undo(id)
        advanceUntilIdle()
        val actual = deletion.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same operation deleted twice EXPECT it still pending`() = runTest(dispatcher) {
        // Prepare
        val id = createOperation(1_000)

        // Do
        deletion.delete(id)
        deletion.delete(id)
        advanceUntilIdle()

        // Check
        assertEquals(id, deletion.pending.value)
    }
}
