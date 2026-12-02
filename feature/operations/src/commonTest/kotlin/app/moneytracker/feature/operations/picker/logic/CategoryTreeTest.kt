package app.moneytracker.feature.operations.picker.logic

import app.moneytracker.core.designsystem.mapping.CategoryVisual
import app.moneytracker.core.designsystem.mapping.categoryColorOf
import kotlin.uuid.Uuid
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import kotlin.test.Test
import kotlin.test.assertEquals

private val all = listOf(transport, market, systemCategory, salary, food, oldCategory, cafe, gift)
private val expenseKinds = setOf(CategoryKind.EXPENSE, CategoryKind.BOTH)
private val incomeKinds = setOf(CategoryKind.INCOME, CategoryKind.BOTH)
private val foodVisual = CategoryVisual("category", categoryColorOf(null, foodId))
private val giftVisual = CategoryVisual("category", categoryColorOf(null, giftId))
private val transportVisual = CategoryVisual("category", categoryColorOf(null, transportId))
private val foodWithIcon = food.copy(icon = "restaurant")
private val cafeWithOwnIcon = cafe.copy(icon = "local_cafe", color = 3)

class CategoryTreeTest {

    @Test
    fun `WHEN no query EXPECT sorted parents with subcategory names and without system archived or other kind`() {
        // Prepare
        val expected = listOf(
            CategoryNode(
                food, listOf(cafe, market), "Cafe, market", expanded = false,
                visuals = mapOf(foodId to foodVisual, cafeId to foodVisual, marketId to foodVisual),
            ),
            CategoryNode(gift, emptyList(), "без подкатегорий", expanded = false, visuals = mapOf(giftId to giftVisual)),
            CategoryNode(transport, emptyList(), "без подкатегорий", expanded = false, visuals = mapOf(transportId to transportVisual)),
        )

        // Do
        val actual = CategoryTree.build(all, expenseKinds, "")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN query matches only a subcategory EXPECT its parent is opened with the matched child`() {
        // Prepare
        val expected = listOf(
            CategoryNode(
                food, listOf(market), "Cafe, market", expanded = true,
                visuals = mapOf(foodId to foodVisual, marketId to foodVisual),
            ),
        )

        // Do
        val actual = CategoryTree.build(all, expenseKinds, "MARK")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN query matches a parent only EXPECT the parent with all children and not opened`() {
        // Prepare
        val expected = listOf(
            CategoryNode(
                food, listOf(cafe, market), "Cafe, market", expanded = false,
                visuals = mapOf(foodId to foodVisual, cafeId to foodVisual, marketId to foodVisual),
            ),
        )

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

    @Test
    fun `WHEN subcategory has no icon EXPECT visuals with the parent icon and color`() {
        // Prepare
        val expected = CategoryVisual("restaurant", categoryColorOf(null, foodId))

        // Do
        val actual = CategoryTree.build(listOf(foodWithIcon, cafe), expenseKinds, "").single().visuals.getValue(cafeId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory has own icon and color EXPECT own icon in the parent color`() {
        // Prepare
        val expected = CategoryVisual("local_cafe", categoryColorOf(null, foodId))

        // Do
        val actual = CategoryTree.build(listOf(foodWithIcon, cafeWithOwnIcon), expenseKinds, "").single().visuals.getValue(cafeId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory has an archived parent EXPECT it is drawn with the parent icon and color`() {
        // Prepare
        val archivedParent = foodWithIcon.copy(archived = true)
        val expected = CategoryVisual("restaurant", categoryColorOf(null, foodId))

        // Do
        val actual = CategoryTree.build(listOf(archivedParent, cafe), expenseKinds, "").single().visuals.getValue(cafeId)

        // Check
        assertEquals(expected, actual)
    }
}
