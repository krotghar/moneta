package app.moneta.feature.operations.deletion

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.operations.table.toInput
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
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val accounts = application.koin.get<AccountRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val recurring = application.koin.get<RecurringOperationRepository>()
    private val deletion = RepositoryOperationDeletion(operations, recurring, CoroutineScope(SupervisorJob() + dispatcher))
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
    fun `WHEN restore refused because the category was deleted EXPECT message instead of a crash`() = runTest(dispatcher) {
        // Prepare
        val categories = application.koin.get<CategoryRepository>()
        val food = categories.create(CategoryInput(null, "Еда", CategoryKind.EXPENSE, archived = false, color = null, icon = null))
        val id = operations.create(OperationInput(day, OperationDetails.Expense(accounts.create(cardInput), 1_000, food, null), null, emptySet()))
        deletion.delete(id)
        advanceUntilIdle()
        categories.delete(food)
        advanceUntilIdle()
        val expected = "Не вернуть: операцию или её категорию с тех пор изменили или удалили"

        // Do
        deletion.undo(id)
        advanceUntilIdle()
        val actual = deletion.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed and deleted the operation itself EXPECT it not brought back and the reason told`() = runTest(dispatcher) {
        // Prepare
        val id = createOperation(1_000)
        deletion.delete(id)
        advanceUntilIdle()
        operations.restore(id)
        operations.update(id, requireNotNull(stored(id)).toInput().copy(comment = "theirs"))
        operations.delete(id)
        val expected = "Не вернуть: операцию или её категорию с тех пор изменили или удалили" to false

        // Do
        deletion.undo(id)
        advanceUntilIdle()
        val actual = deletion.messages.first() to (stored(id) != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family has deleted the operation first EXPECT it not brought back and the reason told`() = runTest(dispatcher) {
        // Prepare
        val id = createOperation(1_000)
        operations.delete(id)
        deletion.delete(id)
        advanceUntilIdle()
        val expected = "Не вернуть: операцию удалили раньше" to false

        // Do
        deletion.undo(id)
        advanceUntilIdle()
        val actual = deletion.messages.first() to (stored(id) != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family posted the payment again EXPECT one operation of it and the reason told`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(cardInput)
        val rent = OperationDetails.Expense(account, 5_000, null, null)
        val rule = recurring.create(RecurringOperationInput(rent, null, RecurrenceRule(day, day, PeriodUnit.MONTH, 1), null))
        val ours = recurring.post(rule, day, OperationInput(day, rent, null, emptySet()))
        deletion.delete(ours)
        advanceUntilIdle()
        val theirs = recurring.post(rule, day, OperationInput(day, rent, null, emptySet()))
        val expected = "Не вернуть: этот платёж уже провели или пропустили" to listOf(theirs)

        // Do
        deletion.undo(ours)
        advanceUntilIdle()
        val actual = deletion.messages.first() to operations.observeOperations().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a posted payment is deleted and undone EXPECT the same operation of it back`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(cardInput)
        val rent = OperationDetails.Expense(account, 5_000, null, null)
        val rule = recurring.create(RecurringOperationInput(rent, null, RecurrenceRule(day, day, PeriodUnit.MONTH, 1), null))
        val ours = recurring.post(rule, day, OperationInput(day, rent, null, emptySet()))
        deletion.delete(ours)
        advanceUntilIdle()
        val expected = listOf(ours) to 1

        // Do
        deletion.undo(ours)
        advanceUntilIdle()
        val actual = operations.observeOperations().first().map { it.id } to recurring.observeHandled().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same operation deleted twice EXPECT it still brought back`() = runTest(dispatcher) {
        // Prepare
        val id = createOperation(1_000)
        deletion.delete(id)
        deletion.delete(id)
        advanceUntilIdle()

        // Do
        deletion.undo(id)
        advanceUntilIdle()
        val actual = stored(id) != null

        // Check
        assertEquals(true, actual)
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
