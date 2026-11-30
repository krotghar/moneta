package app.moneytracker.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.repository.SqlAccountRepository
import app.moneytracker.core.database.repository.SqlBudgetRepository
import app.moneytracker.core.database.repository.SqlCategoryRepository
import app.moneytracker.core.database.repository.SqlOperationRepository
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.budget.AllocationChange
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.ExternalSource
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationInput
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
import kotlinx.datetime.YearMonth

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))

private val categoryUuid1 = Uuid.parse("00000000-0000-0000-0000-000000000031")
private val categoryUuid2 = Uuid.parse("00000000-0000-0000-0000-000000000032")
private val categoryUuid3 = Uuid.parse("00000000-0000-0000-0000-000000000033")
private val accountUuid = Uuid.parse("00000000-0000-0000-0000-000000000011")
private val operationUuid = Uuid.parse("00000000-0000-0000-0000-000000000021")

private val food = CategoryInput(null, "Food", CategoryKind.EXPENSE, archived = false, color = 0x336699, icon = "apple")
private val groceries = CategoryInput(
    parentId = CategoryId(categoryUuid1),
    name = "Groceries",
    kind = CategoryKind.EXPENSE,
    archived = false,
    color = null,
    icon = null,
)
private val subOfGroceries = groceries.copy(parentId = CategoryId(categoryUuid2), name = "Bread")
private val foodRef = ExternalRef(ExternalSource.ZENMONEY, "zm-category-1")
private val lowerCaseCategory = food.copy(name = "арбуз")
private val upperCaseCategory = food.copy(name = "Борщ")
private val lateCategory = food.copy(name = "вода")
private val allocationUuid = Uuid.parse("00000000-0000-0000-0000-000000000081")
private val goalUuid = Uuid.parse("00000000-0000-0000-0000-000000000091")
private val archivedFood = food.copy(archived = true)
private val wallet = AccountInput(
    "Wallet", AccountType.CASH, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null,
)

class CategoryRepositoryTest {
    private val ids = ArrayDeque(listOf(categoryUuid1, categoryUuid2, categoryUuid3, accountUuid, operationUuid, allocationUuid))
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
    private val repository = SqlCategoryRepository(database, writer, { ids.removeFirst() }, dispatcher)
    private val accounts = SqlAccountRepository(database, writer, { ids.removeFirst() }, dispatcher)
    private val operations = SqlOperationRepository(database, writer, { ids.removeFirst() }, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN subcategory created EXPECT it is observed with parent`() = runTest(dispatcher) {
        // Prepare
        val parentId = repository.create(food)
        val expected = Category(
            id = CategoryId(categoryUuid2),
            parentId = parentId,
            name = "Groceries",
            kind = CategoryKind.EXPENSE,
            archived = false,
            isSystem = false,
            color = null,
            icon = null,
            externalRef = null,
            meta = RecordMeta(NOW, NOW, null, authorId),
        )

        // Do
        val id = repository.create(groceries)
        val actual = repository.observeCategory(id).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN third level category created EXPECT InvalidInput`() = runTest(dispatcher) {
        // Prepare
        repository.create(food)
        repository.create(groceries)

        // Do / Check
        assertFailsWith<DomainException.InvalidInput> { repository.create(subOfGroceries) }
    }

    @Test
    fun `WHEN system category deleted EXPECT Conflict`() = runTest(dispatcher) {
        // Prepare / Do / Check
        assertFailsWith<DomainException.Conflict> { repository.delete(CategoryId.UNCATEGORIZED) }
    }

    @Test
    fun `WHEN category with live operation deleted EXPECT Conflict`() = runTest(dispatcher) {
        // Prepare
        val categoryId = repository.create(food)
        val accountId = accounts.create(wallet)
        operations.create(
            OperationInput(
                LocalDate(2026, 3, 1),
                OperationDetails.Expense(accountId, 1_000, categoryId, null),
                null,
                emptySet(),
            ),
        )

        // Do / Check
        assertFailsWith<DomainException.Conflict> { repository.delete(categoryId) }
    }

    @Test
    fun `WHEN category archived EXPECT it is hidden from non-archived list`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(food)
        val expected = listOf(CategoryId.UNCATEGORIZED)

        // Do
        repository.update(id, archivedFood)
        val actual = repository.observeCategories(includeArchived = false).first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN system category updated EXPECT Conflict`() = runTest(dispatcher) {
        // Prepare / Do / Check
        assertFailsWith<DomainException.Conflict> { repository.update(CategoryId.UNCATEGORIZED, food) }
    }

    @Test
    fun `WHEN category with children gets parent EXPECT Conflict`() = runTest(dispatcher) {
        // Prepare
        val parentId = repository.create(food)
        repository.create(groceries)
        val otherId = repository.create(lowerCaseCategory)

        // Do / Check
        assertFailsWith<DomainException.Conflict> { repository.update(parentId, food.copy(parentId = otherId)) }
    }

    @Test
    fun `WHEN category made its own parent EXPECT InvalidInput`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(food)

        // Do / Check
        assertFailsWith<DomainException.InvalidInput> { repository.update(id, food.copy(parentId = id)) }
    }

    @Test
    fun `WHEN category with live allocation deleted EXPECT Conflict`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(food)
        SqlBudgetRepository(database, writer, { ids.removeFirst() }, dispatcher)
            .setAllocations(listOf(AllocationChange(id, YearMonth(2026, 11), Money(1_000, CurrencyCode("AMD")))))

        // Do / Check
        assertFailsWith<DomainException.Conflict> { repository.delete(id) }
    }

    @Test
    fun `WHEN category with live goal deleted EXPECT Conflict`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(food)
        driver.execute(
            null,
            "INSERT INTO category_goal VALUES ('$goalUuid', '${id.value}', 'MONTHLY_AMOUNT', 1000, 'AMD', NULL, 0, 0, NULL, '${authorId.value}')",
            0,
        )

        // Do / Check
        assertFailsWith<DomainException.Conflict> { repository.delete(id) }
    }

    @Test
    fun `WHEN category deleted EXPECT findByExternalRef still returns it with deletedAt`() = runTest(dispatcher) {
        // Prepare
        val expected = NOW
        val id = repository.create(food, foodRef)

        // Do
        repository.delete(id)
        val actual = repository.findByExternalRef(foodRef)?.meta?.deletedAt

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN categories observed EXPECT names ordered case-insensitively`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf("Uncategorized", "арбуз", "Борщ", "вода")
        repository.create(lateCategory)
        repository.create(upperCaseCategory)
        repository.create(lowerCaseCategory)

        // Do
        val actual = repository.observeCategories().first().map { it.name }

        // Check
        assertEquals(expected, actual)
    }
}
