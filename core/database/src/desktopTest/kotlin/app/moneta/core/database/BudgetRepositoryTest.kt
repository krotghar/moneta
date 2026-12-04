package app.moneta.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlBudgetRepository
import app.moneta.core.database.repository.SqlCategoryRepository
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.budget.BudgetAllocation
import app.moneta.core.model.budget.BudgetAllocationId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.YearMonth
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val AMD = CurrencyCode("AMD")

private val foodUuid = Uuid.parse("00000000-0000-0000-0000-000000000031")
private val salaryUuid = Uuid.parse("00000000-0000-0000-0000-000000000032")
private val allocationUuid1 = Uuid.parse("00000000-0000-0000-0000-000000000081")
private val allocationUuid2 = Uuid.parse("00000000-0000-0000-0000-000000000082")
private val allocationUuid3 = Uuid.parse("00000000-0000-0000-0000-000000000083")

private val food = CategoryId(foodUuid)

private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)

private val zmAllocation = ExternalRef(ExternalSource.ZENMONEY, "tag-1|2026-11-01")

class BudgetRepositoryTest {
    private val ids = ArrayDeque(
        listOf(
            foodUuid, salaryUuid, allocationUuid1, allocationUuid2, allocationUuid3,
        ),
    )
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
    private val idGenerator = { ids.removeFirst() }
    private val repository = SqlBudgetRepository(database, writer, idGenerator, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    private suspend fun createCategories() {
        val categories = SqlCategoryRepository(database, writer, idGenerator, dispatcher)
        categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null))
        categories.create(CategoryInput(null, "Salary", CategoryKind.INCOME, false, null, null))
    }

    @Test
    fun `WHEN allocation set EXPECT it is observed with meta`() = runTest(dispatcher) {
        // Prepare
        ids.clear()
        ids.addAll(listOf(foodUuid, salaryUuid, allocationUuid1))
        createCategories()
        val expected = listOf(
            BudgetAllocation(
                id = BudgetAllocationId(allocationUuid1),
                categoryId = food,
                month = november,
                amount = Money(50_000, AMD),
                externalRef = zmAllocation,
                meta = RecordMeta(NOW, NOW, null, authorId),
            ),
        )

        // Do
        repository.setAllocations(listOf(AllocationChange(food, november, Money(50_000, AMD), zmAllocation)))
        val actual = repository.observeAllocations(november, november).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation set twice for same category and month EXPECT same row updated`() = runTest(dispatcher) {
        // Prepare
        ids.clear()
        ids.addAll(listOf(foodUuid, salaryUuid, allocationUuid1, allocationUuid2))
        createCategories()
        val expected = listOf(
            BudgetAllocation(
                id = BudgetAllocationId(allocationUuid1),
                categoryId = food,
                month = november,
                amount = Money(70_000, AMD),
                externalRef = null,
                meta = RecordMeta(NOW, NOW, null, authorId),
            ),
        )

        // Do
        repository.setAllocations(listOf(AllocationChange(food, november, Money(50_000, AMD))))
        repository.setAllocations(listOf(AllocationChange(food, november, Money(70_000, AMD))))
        val actual = repository.observeAllocations(november, november).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN negative allocation set EXPECT it is stored`() = runTest(dispatcher) {
        // Prepare
        ids.clear()
        ids.addAll(listOf(foodUuid, salaryUuid, allocationUuid1))
        createCategories()
        val expected = listOf(
            BudgetAllocation(
                id = BudgetAllocationId(allocationUuid1),
                categoryId = food,
                month = november,
                amount = Money(-12_000, AMD),
                externalRef = null,
                meta = RecordMeta(NOW, NOW, null, authorId),
            ),
        )

        // Do
        repository.setAllocations(listOf(AllocationChange(food, november, Money(-12_000, AMD))))
        val actual = repository.observeAllocations(november, november).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocations observed for month range EXPECT only months inside it`() = runTest(dispatcher) {
        // Prepare
        ids.clear()
        ids.addAll(listOf(foodUuid, salaryUuid, allocationUuid1, allocationUuid2, allocationUuid3))
        createCategories()
        repository.setAllocations(
            listOf(
                AllocationChange(food, october, Money(1_000, AMD)),
                AllocationChange(food, november, Money(2_000, AMD)),
                AllocationChange(food, december, Money(3_000, AMD)),
            ),
        )
        val meta = RecordMeta(NOW, NOW, null, authorId)
        val expected = listOf(
            BudgetAllocation(BudgetAllocationId(allocationUuid2), food, november, Money(2_000, AMD), null, meta),
            BudgetAllocation(BudgetAllocationId(allocationUuid3), food, december, Money(3_000, AMD), null, meta),
        )

        // Do
        val actual = repository.observeAllocations(november, december).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation set again with external ref EXPECT ref attached to existing row`() = runTest(dispatcher) {
        // Prepare
        ids.clear()
        ids.addAll(listOf(foodUuid, salaryUuid, allocationUuid1, allocationUuid2))
        createCategories()
        val expected = zmAllocation
        repository.setAllocations(listOf(AllocationChange(food, november, Money(50_000, AMD))))

        // Do
        repository.setAllocations(listOf(AllocationChange(food, november, Money(70_000, AMD), zmAllocation)))
        val actual = repository.observeAllocations(november, november).first().single().externalRef

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation deleted EXPECT findAllocationByExternalRef still returns it with deletedAt`() =
        runTest(dispatcher) {
            // Prepare
            ids.clear()
            ids.addAll(listOf(foodUuid, salaryUuid, allocationUuid1))
            createCategories()
            val expected = NOW
            repository.setAllocations(listOf(AllocationChange(food, november, Money(50_000, AMD), zmAllocation)))
            driver.execute(
                null,
                "UPDATE budget_allocation SET deleted_at = ${NOW.toEpochMilliseconds()} WHERE id = '$allocationUuid1'",
                0,
            )

            // Do
            val actual = repository.findAllocationByExternalRef(zmAllocation)?.meta?.deletedAt

            // Check
            assertEquals(expected, actual)
        }

    @Test
    fun `WHEN allocation set again without external ref EXPECT existing ref kept`() = runTest(dispatcher) {
        // Prepare
        ids.clear()
        ids.addAll(listOf(foodUuid, salaryUuid, allocationUuid1, allocationUuid2))
        createCategories()
        val expected = listOf(
            BudgetAllocation(
                id = BudgetAllocationId(allocationUuid1),
                categoryId = food,
                month = november,
                amount = Money(70_000, AMD),
                externalRef = zmAllocation,
                meta = RecordMeta(NOW, NOW, null, authorId),
            ),
        )
        repository.setAllocations(listOf(AllocationChange(food, november, Money(50_000, AMD), zmAllocation)))

        // Do
        repository.setAllocations(listOf(AllocationChange(food, november, Money(70_000, AMD))))
        val actual = repository.observeAllocations(november, november).first()

        // Check
        assertEquals(expected, actual)
    }
}
