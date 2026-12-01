package app.moneytracker.feature.operations.picker.logic

import kotlin.uuid.Uuid
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import kotlin.test.Test
import kotlin.test.assertEquals

private val all = listOf(transport, market, systemCategory, salary, food, oldCategory, cafe, gift)
private val expenseKinds = setOf(CategoryKind.EXPENSE, CategoryKind.BOTH)
private val incomeKinds = setOf(CategoryKind.INCOME, CategoryKind.BOTH)

class CategoryTreeTest {

    @Test
    fun `WHEN no query EXPECT sorted parents with subcategory names and without system archived or other kind`() {
        // Prepare
        val expected = listOf(
            CategoryNode(food, listOf(cafe, market), "Cafe, market", expanded = false),
            CategoryNode(gift, emptyList(), "без подкатегорий", expanded = false),
            CategoryNode(transport, emptyList(), "без подкатегорий", expanded = false),
        )

        // Do
        val actual = CategoryTree.build(all, expenseKinds, "")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN query matches only a subcategory EXPECT its parent is opened with the matched child`() {
        // Prepare
        val expected = listOf(CategoryNode(food, listOf(market), "Cafe, market", expanded = true))

        // Do
        val actual = CategoryTree.build(all, expenseKinds, "MARK")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN query matches a parent only EXPECT the parent with all children and not opened`() {
        // Prepare
        val expected = listOf(CategoryNode(food, listOf(cafe, market), "Cafe, market", expanded = false))

        // Do
        val actual = CategoryTree.build(all, expenseKinds, "foo")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income kinds requested EXPECT income and both categories`() {
        // Prepare
        val expected = listOf(gift.name, salary.name)

        // Do
        val actual = CategoryTree.build(all, incomeKinds, "").map { it.parent.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory has an archived parent EXPECT it is listed as a top level category`() {
        // Prepare
        val orphan = market.copy(id = CategoryId(Uuid.fromLongs(1, 99)), name = "Orphan", parentId = oldId)
        val expected = listOf("Food", "Gift", "Orphan", "Transport")

        // Do
        val actual = CategoryTree.build(all + orphan, expenseKinds, "").map { it.parent.name }

        // Check
        assertEquals(expected, actual)
    }
}
