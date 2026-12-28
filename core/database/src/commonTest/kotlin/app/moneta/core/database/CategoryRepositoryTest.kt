package app.moneta.core.database

import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlBudgetRepository
import app.moneta.core.database.repository.SqlCategoryRepository
import app.moneta.core.database.repository.SqlOperationRepository
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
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
    private val driver = newTestDriver()
    private val database = MonetaDatabase(driver)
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

    private fun everything(): List<Any> =
        database.syncQueries.allCategories().executeAsList() + database.changeLogQueries.selectAll().executeAsList()

    @Test
    fun `WHEN deleted subcategory restored EXPECT it observed with same id, meta and import key and the change logged`() = runTest(dispatcher) {
        // Prepare
        repository.create(food)
        val id = repository.create(groceries, foodRef)
        val expected = repository.observeCategories().first() to listOf("CREATE", "CREATE", "DELETE", "UPDATE")
        repository.delete(id)

        // Do
        repository.restore(id)
        val actual = repository.observeCategories().first() to database.changeLogQueries.selectAll().executeAsList().map { it.change_type }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category restored twice EXPECT the second time writes nothing`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(food)
        repository.delete(id)
        repository.restore(id)
        val expected = everything()

        // Do
        repository.restore(id)
        val actual = everything()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN unknown category restored EXPECT NotFound`() = runTest(dispatcher) {
        // Do / Check
        assertFailsWith<DomainException.NotFound> { repository.restore(CategoryId(categoryUuid1)) }
    }

    @Test
    fun `WHEN subcategory restored after its parent deleted EXPECT both back`() = runTest(dispatcher) {
        // Prepare
        val parent = repository.create(food)
        val id = repository.create(groceries)
        repository.delete(id)
        repository.delete(parent)
        val expected = mapOf(parent to null, id to parent)

        // Do
        repository.restore(id)
        val actual = repository.observeCategories().first().filter { !it.isSystem }.associate { it.id to it.parentId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category restored after a new one of its level took its name EXPECT NameTaken and nothing written`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(food, foodRef)
        repository.delete(id)
        repository.create(archivedFood.copy(name = "FOOD", kind = CategoryKind.BOTH))
        val expected = "Food" to everything()

        // Do
        val error = assertFailsWith<DomainException.NameTaken> { repository.restore(id) }
        val actual = error.name to everything()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category restored while others with its name are of another level and kind EXPECT it live`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(lateCategory)
        val parent = repository.create(food)
        repository.delete(id)
        repository.create(lateCategory.copy(kind = CategoryKind.INCOME))
        ids.addFirst(goalUuid)
        repository.create(lateCategory.copy(parentId = parent))
        val expected = 3

        // Do
        repository.restore(id)
        val actual = repository.observeCategories().first().count { it.name == lateCategory.name }

        // Check
        assertEquals(expected, actual)
    }
}
