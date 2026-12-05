package app.moneta.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlCategoryRepository
import app.moneta.core.database.repository.SqlOperationRepository
import app.moneta.core.database.repository.SqlTagRepository
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val AMD = CurrencyCode("AMD")

private val accountUuid = Uuid.parse("00000000-0000-0000-0000-000000000011")
private val categoryUuid = Uuid.parse("00000000-0000-0000-0000-000000000031")
private val tagUuid1 = Uuid.parse("00000000-0000-0000-0000-000000000051")
private val tagUuid2 = Uuid.parse("00000000-0000-0000-0000-000000000052")
private val operationUuid1 = Uuid.parse("00000000-0000-0000-0000-000000000061")
private val operationUuid2 = Uuid.parse("00000000-0000-0000-0000-000000000062")

private val account = AccountId(accountUuid)
private val category = CategoryId(categoryUuid)
private val tag1 = TagId(tagUuid1)
private val tag2 = TagId(tagUuid2)
private val date = LocalDate(2026, 11, 10)

private val expenseWithTag = OperationInput(
    date = date,
    details = OperationDetails.Expense(account, 1_500, category, null),
    comment = "lunch",
    tagIds = setOf(tag1),
)
private val expenseWithOtherTagAndComment = expenseWithTag.copy(comment = "dinner", tagIds = setOf(tag2))
private val secondExpense = expenseWithTag.copy(comment = "coffee", tagIds = emptySet())

@OptIn(ExperimentalCoroutinesApi::class)
class OperationsSnapshotTest {
    private val ids = ArrayDeque(listOf(accountUuid, categoryUuid, tagUuid1, tagUuid2, operationUuid1, operationUuid2))
    private val driver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { put("foreign_keys", "true") },
        MonetaDatabase.Schema,
    )
    private val database = MonetaDatabase(driver)
    private val dispatcher = UnconfinedTestDispatcher()
    private val clock = object : Clock {
        override fun now() = NOW
    }
    private val writer = RecordWriter(database, clock, { authorId }, dispatcher)
    private val idGenerator = { ids.removeFirst() }
    private val accounts = SqlAccountRepository(database, writer, idGenerator, dispatcher)
    private val categories = SqlCategoryRepository(database, writer, idGenerator, dispatcher)
    private val tags = SqlTagRepository(database, writer, idGenerator, dispatcher)
    private val repository = SqlOperationRepository(database, writer, idGenerator, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @BeforeTest
    fun setUp() = runTest(dispatcher) {
        accounts.create(AccountInput("Cash AMD", AccountType.CASH, AMD, true, false, 0, LocalDate(2026, 1, 1), null))
        categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null))
        tags.create(TagInput("trip", false))
        tags.create(TagInput("work", false))
    }

    @Test
    fun `WHEN operation with tags updated EXPECT all operations emitted once`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseWithTag)
        val collected = mutableListOf<List<Operation>>()
        backgroundScope.launch { repository.observeOperations().toList(collected) }
        advanceUntilIdle()
        val before = collected.size

        // Do
        repository.update(id, expenseWithOtherTagAndComment)
        advanceUntilIdle()

        // Check
        val expected = 1
        val actual = collected.size - before
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tags of observed operation changed EXPECT last snapshot has the new tags`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseWithTag)
        val collected = mutableListOf<List<Operation>>()
        backgroundScope.launch { repository.observeOperations().toList(collected) }
        advanceUntilIdle()

        // Do
        repository.update(id, expenseWithOtherTagAndComment)
        advanceUntilIdle()

        // Check
        val expected = setOf(tag2)
        val actual = collected.last().single().tagIds
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two collectors observe all operations EXPECT the same snapshot`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseWithTag)
        val first = mutableListOf<List<Operation>>()
        val second = mutableListOf<List<Operation>>()
        backgroundScope.launch { repository.observeOperations().toList(first) }
        backgroundScope.launch { repository.observeOperations().toList(second) }
        advanceUntilIdle()

        // Do
        repository.update(id, expenseWithOtherTagAndComment)
        advanceUntilIdle()

        // Check
        val expected = first.last()
        val actual = second.last()
        assertSame(expected, actual)
    }

    @Test
    fun `WHEN all collectors left and operation added EXPECT next read has it`() = runTest(dispatcher) {
        // Prepare
        val firstId = repository.create(expenseWithTag)
        val collector = backgroundScope.launch { repository.observeOperations().toList(mutableListOf()) }
        advanceUntilIdle()
        collector.cancel()
        advanceUntilIdle()

        // Do
        val secondId: OperationId = repository.create(secondExpense)

        // Check
        val expected = setOf(firstId, secondId)
        val actual = repository.observeOperations().first().map { it.id }.toSet()
        assertEquals(expected, actual)
    }
}
