package app.moneytracker.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.repository.SqlAccountRepository
import app.moneytracker.core.database.repository.SqlCategoryRepository
import app.moneytracker.core.database.repository.SqlOperationRepository
import app.moneytracker.core.database.repository.SqlTagRepository
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationFilter
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.model.tag.TagInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val AMD = CurrencyCode("AMD")

private val cashUuid = Uuid.parse("00000000-0000-0000-0000-000000000011")
private val cardUuid = Uuid.parse("00000000-0000-0000-0000-000000000012")
private val foodUuid = Uuid.parse("00000000-0000-0000-0000-000000000031")
private val tagUuid = Uuid.parse("00000000-0000-0000-0000-000000000051")
private val foodOperationUuid = Uuid.parse("00000000-0000-0000-0000-000000000061")
private val transferOperationUuid = Uuid.parse("00000000-0000-0000-0000-000000000062")
private val uncategorizedOperationUuid = Uuid.parse("00000000-0000-0000-0000-000000000063")
private val taggedOperationUuid = Uuid.parse("00000000-0000-0000-0000-000000000064")

private val cash = AccountId(cashUuid)
private val card = AccountId(cardUuid)
private val food = CategoryId(foodUuid)
private val tag = TagId(tagUuid)

private val foodOperation = OperationInput(
    LocalDate(2026, 11, 10), OperationDetails.Expense(cash, 1_000, food, null), null, emptySet(),
)
private val transferOperation = OperationInput(
    LocalDate(2026, 11, 20), OperationDetails.Transfer(cash, 2_000, card, 2_000, null), null, emptySet(),
)
private val uncategorizedOperation = OperationInput(
    LocalDate(2026, 11, 25), OperationDetails.Expense(card, 300, null, null), null, emptySet(),
)
private val taggedOperation = OperationInput(
    LocalDate(2026, 12, 1), OperationDetails.Expense(card, 400, null, null), null, setOf(tag),
)

class OperationFilterTest {
    private val ids = ArrayDeque(
        listOf(
            cashUuid, cardUuid, foodUuid, tagUuid,
            foodOperationUuid, transferOperationUuid, uncategorizedOperationUuid, taggedOperationUuid,
        ),
    )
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
    private val idGenerator = { ids.removeFirst() }
    private val repository = SqlOperationRepository(database, writer, idGenerator, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @BeforeTest
    fun setUp() = runTest(dispatcher) {
        val accounts = SqlAccountRepository(database, writer, idGenerator, dispatcher)
        accounts.create(AccountInput("Cash", AccountType.CASH, AMD, true, false, 0, LocalDate(2026, 1, 1), null))
        accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 0, LocalDate(2026, 1, 1), null))
        SqlCategoryRepository(database, writer, idGenerator, dispatcher)
            .create(CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null))
        SqlTagRepository(database, writer, idGenerator, dispatcher).create(TagInput("trip", false))
        repository.create(foodOperation)
        repository.create(transferOperation)
        repository.create(uncategorizedOperation)
        repository.create(taggedOperation)
    }

    @Test
    fun `WHEN filtered by account EXPECT operations of both transfer sides newest first`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf(
            OperationId(taggedOperationUuid),
            OperationId(uncategorizedOperationUuid),
            OperationId(transferOperationUuid),
        )

        // Do
        val actual = repository.observeOperations(OperationFilter(accountId = card)).first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN filtered by category EXPECT only its operations`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf(OperationId(foodOperationUuid))

        // Do
        val actual = repository.observeOperations(OperationFilter(categoryId = food)).first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN filtered by only uncategorized EXPECT operations without category`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf(
            OperationId(taggedOperationUuid),
            OperationId(uncategorizedOperationUuid),
            OperationId(transferOperationUuid),
        )

        // Do
        val actual = repository.observeOperations(OperationFilter(onlyUncategorized = true)).first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN filtered by tag EXPECT only tagged operations`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf(OperationId(taggedOperationUuid))

        // Do
        val actual = repository.observeOperations(OperationFilter(tagId = tag)).first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN filtered by date range EXPECT operations inside inclusive bounds`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf(OperationId(uncategorizedOperationUuid), OperationId(transferOperationUuid))
        val filter = OperationFilter(from = LocalDate(2026, 11, 20), to = LocalDate(2026, 11, 25))

        // Do
        val actual = repository.observeOperations(filter).first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }
}
