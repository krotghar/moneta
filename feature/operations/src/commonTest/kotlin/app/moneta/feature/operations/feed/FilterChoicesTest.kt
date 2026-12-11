package app.moneta.feature.operations.feed

import app.moneta.core.model.category.CategoryId
import kotlin.test.Test
import kotlin.test.assertEquals

private val foodItem = FilterItem(foodId, "Еда")
private val cafeItem = FilterItem(cafeId, "Кафе", indented = true)
private val taxiItem = FilterItem(taxiId, "Такси")
private val items = listOf(foodItem, cafeItem, taxiItem)

class FilterChoicesTest {

    @Test
    fun `WHEN text matches a subcategory EXPECT it with its parent`() {
        // Prepare
        val expected = listOf(foodItem, cafeItem)

        // Do
        val actual = FilterChoices.matching(items, "каф")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text matches a parent and its child EXPECT the parent once`() {
        // Prepare
        val expected = listOf(FilterItem(foodId, "Кафе и еда"), cafeItem)

        // Do
        val actual = FilterChoices.matching(listOf(FilterItem(foodId, "Кафе и еда"), cafeItem, taxiItem), "кафе")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text is blank EXPECT all items`() {
        // Prepare
        val expected: List<FilterItem<CategoryId>> = items

        // Do
        val actual = FilterChoices.matching(items, "")

        // Check
        assertEquals(expected, actual)
    }
}
