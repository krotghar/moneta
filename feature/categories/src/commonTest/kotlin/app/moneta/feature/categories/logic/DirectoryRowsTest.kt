package app.moneta.feature.categories.logic

import app.moneta.core.model.budget.BudgetAllocation
import app.moneta.core.model.budget.BudgetAllocationId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val today = LocalDate(2026, 11, 10)
private val tripId = TagId(Uuid.fromLongs(8, 1))
private val trip = Tag(tripId, "Trip", false, null, meta)
private val all = listOf(oldCategory, salary, transport, cafe, food, gift, systemCategory)

private fun allocation(category: CategoryId, amount: Long, month: Int = 11) = BudgetAllocation(
    BudgetAllocationId(Uuid.fromLongs(8, amount)), category, YearMonth(2026, month), Money(amount, CurrencyCode("AMD")), null, meta,
)

private fun rows(archiveOpen: Boolean = false, allocations: List<BudgetAllocation> = emptyList()) = DirectoryRows.build(
    all,
    listOf(
        cafeExpenseOne.copy(tagIds = setOf(tripId)),
        cafeExpenseTwo.copy(date = LocalDate(2026, 12, 1)),
        foodExpense.copy(date = LocalDate(2026, 10, 1)),
    ),
    listOf(trip),
    allocations,
    today,
    archiveOpen,
)

private fun name(row: DirectoryRow) = when (row) {
    is DirectoryRow.Header -> "# ${row.title}"
    is DirectoryRow.CategoryItem -> (if (row.isSubcategory) "- " else "") + row.category.name
    is DirectoryRow.TagItem -> "tag ${row.tag.name}"
}

class DirectoryRowsTest {

    @Test
    fun `WHEN rows built EXPECT expenses with subcategories then incomes, tags and the closed archive`() {
        // Prepare
        val expected = listOf("Food", "- Cafe", "Gift", "Transport", "# Доходы", "Salary", "# Метки", "tag Trip", "# Архив · 1")

        // Do
        val actual = rows().map(::name)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archive opened EXPECT archived categories after its row`() {
        // Prepare
        val expected = listOf("# Архив · 1", "Old")

        // Do
        val actual = rows(archiveOpen = true).map(::name).takeLast(2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rows built EXPECT every key unique with the prefix of its kind`() {
        // Prepare
        val expected = listOf("c:", "c:", "c:", "c:", "h:", "c:", "h:", "t:", "h:", "c:") to 10

        // Do
        val keys = rows(archiveOpen = true).map { it.key }
        val actual = keys.map { it.take(2) } to keys.toSet().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rows built EXPECT headings and top level categories bold`() {
        // Prepare
        val expected = listOf("Food", "Gift", "Transport", "# Доходы", "Salary", "# Метки", "# Архив · 1")

        // Do
        val actual = rows().filter { it.isGroup }.map(::name)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category has subcategories EXPECT their operations counted and planned ones not the last`() {
        // Prepare
        val expected = listOf(3 to LocalDate(2026, 11, 1), 2 to LocalDate(2026, 11, 1))

        // Do
        val actual = rows().filterIsInstance<DirectoryRow.CategoryItem>().take(2).map { it.operationCount to it.lastDate }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money is allocated EXPECT it on subcategories and childless expenses of the current month only`() {
        // Prepare
        val allocations = listOf(
            allocation(foodId, 100),
            allocation(cafeId, 200),
            allocation(transportId, 300, month = 10),
            allocation(giftId, 400),
            allocation(salaryId, 500),
        )
        val expected = listOf("Cafe" to 200L, "Gift" to 400L)

        // Do
        val actual = rows(allocations = allocations).filterIsInstance<DirectoryRow.CategoryItem>()
            .mapNotNull { row -> row.allocated?.let { row.category.name to it.amountMinor } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag stands on an operation EXPECT its count and last date`() {
        // Prepare
        val expected = DirectoryRow.TagItem(trip, 1, LocalDate(2026, 11, 1))

        // Do
        val actual = rows().filterIsInstance<DirectoryRow.TagItem>().single()

        // Check
        assertEquals(expected, actual)
    }
}
