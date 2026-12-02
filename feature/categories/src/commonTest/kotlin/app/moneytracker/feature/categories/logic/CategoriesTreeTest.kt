package app.moneytracker.feature.categories.logic

import app.moneytracker.core.designsystem.mapping.CategoryVisual
import app.moneytracker.core.designsystem.mapping.categoryColorOf
import app.moneytracker.core.designsystem.theme.CategoryColor
import kotlin.test.Test
import kotlin.test.assertEquals

private val categories = listOf(transport, cafe, systemCategory, salary, food, oldCategory, gift)
private val foodVisual = CategoryVisual("category", categoryColorOf(null, foodId))
private val giftVisual = CategoryVisual("category", categoryColorOf(null, giftId))
private val transportVisual = CategoryVisual("category", categoryColorOf(null, transportId))
private val oldVisual = CategoryVisual("category", categoryColorOf(null, oldId))
private val styledFood = food.copy(icon = "restaurant", color = 2)
private val styledVisual = CategoryVisual("restaurant", CategoryColor.Ochre)
private val operations = listOf(cafeExpenseOne, cafeExpenseTwo, foodExpense, transportTransfer, oldExpense)

class CategoriesTreeTest {

    @Test
    fun `WHEN expenses segment built EXPECT parents with counts of own and child operations and plural subtitles`() {
        // Prepare
        val expected = listOf(
            CategoryGroup(food, listOf(CategoryChild(cafe, 2, foodVisual)), 3, "1 подкатегория · 3 операции", foodVisual),
            CategoryGroup(gift, emptyList(), 0, "0 операций", giftVisual),
            CategoryGroup(transport, emptyList(), 1, "1 операция", transportVisual),
        )

        // Do
        val actual = CategoriesTree.build(categories, operations, CategorySegment.Expenses).groups

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived category exists EXPECT it is in the archive list and not in groups`() {
        // Prepare
        val expected = listOf(CategoryChild(oldCategory, 1, oldVisual))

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
    fun `WHEN a subcategory has no icon EXPECT its row draws the parent's icon and colour`() {
        // Prepare
        val expected = listOf(CategoryChild(cafe, 2, styledVisual))

        // Do
        val actual = CategoriesTree.build(categories - food + styledFood, operations, CategorySegment.Expenses).groups
            .first { it.parent.id == foodId }.children

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an archived subcategory's parent is active EXPECT the parent's colour`() {
        // Prepare
        val archivedCafe = cafe.copy(archived = true)
        val expected = listOf(CategoryChild(archivedCafe, 2, styledVisual))

        // Do
        val actual = CategoriesTree.build(categories - food - cafe + styledFood + archivedCafe, operations, CategorySegment.Expenses).archived
            .filter { it.category.id == cafeId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an archived subcategory's parent is archived EXPECT the parent's icon and colour`() {
        // Prepare
        val archivedFood = styledFood.copy(archived = true)
        val archivedCafe = cafe.copy(archived = true)
        val expected = listOf(CategoryChild(archivedCafe, 2, styledVisual))

        // Do
        val actual = CategoriesTree.build(categories - food - cafe + archivedFood + archivedCafe, operations, CategorySegment.Expenses).archived
            .filter { it.category.id == cafeId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an active subcategory's parent is archived EXPECT the parent's icon and colour`() {
        // Prepare
        val expected = styledVisual

        // Do
        val actual = CategoriesTree.build(categories - food + styledFood.copy(archived = true), operations, CategorySegment.Expenses).groups
            .single { it.parent.id == cafeId }.visual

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
