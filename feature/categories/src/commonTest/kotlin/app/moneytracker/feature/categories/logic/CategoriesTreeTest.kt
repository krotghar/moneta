package app.moneytracker.feature.categories.logic

import kotlin.test.Test
import kotlin.test.assertEquals

private val categories = listOf(transport, cafe, systemCategory, salary, food, oldCategory, gift)
private val operations = listOf(cafeExpenseOne, cafeExpenseTwo, foodExpense, transportTransfer, oldExpense)

class CategoriesTreeTest {

    @Test
    fun `WHEN expenses segment built EXPECT parents with counts of own and child operations and plural subtitles`() {
        // Prepare
        val expected = listOf(
            CategoryGroup(food, listOf(CategoryChild(cafe, 2)), 3, "1 подкатегория · 3 операции"),
            CategoryGroup(gift, emptyList(), 0, "0 операций"),
            CategoryGroup(transport, emptyList(), 1, "1 операция"),
        )

        // Do
        val actual = CategoriesTree.build(categories, operations, CategorySegment.Expenses).groups

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived category exists EXPECT it is in the archive list and not in groups`() {
        // Prepare
        val expected = listOf(CategoryChild(oldCategory, 1))

        // Do
        val actual = CategoriesTree.build(categories, operations, CategorySegment.Expenses).archived

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN incomes segment built EXPECT income and both kinds only`() {
        // Prepare
        val expected = listOf("Gift", "Salary")

        // Do
        val actual = CategoriesTree.build(categories, operations, CategorySegment.Incomes).groups.map { it.parent.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tags segment built EXPECT no categories`() {
        // Prepare
        val expected = CategoriesTreeResult(emptyList(), emptyList())

        // Do
        val actual = CategoriesTree.build(categories, operations, CategorySegment.Tags)

        // Check
        assertEquals(expected, actual)
    }
}
