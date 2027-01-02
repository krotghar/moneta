package app.moneta.feature.operations.ios

import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.feature.operations.picker.CategoryAllState
import app.moneta.feature.operations.picker.logic.CategoryTree
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val moment = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val meta = RecordMeta(moment, moment, null, AuthorId(Uuid.fromLongs(1, 1)))

private fun id(n: Long) = CategoryId(Uuid.fromLongs(5, n))

private fun category(n: Long, name: String, parent: Long? = null, kind: CategoryKind = CategoryKind.EXPENSE) =
    Category(id(n), parent?.let(::id), name, kind, false, false, null, null, null, meta)

class IosCategoriesTest {

    private val expenses = listOf(category(1, "Аренда"), category(2, "Еда"), category(3, "Кафе", parent = 2), category(4, "Рынок", parent = 2), category(5, "Связь"))

    private fun nodes(categories: List<Category>) = CategoryTree.build(categories, setOf(CategoryKind.EXPENSE, CategoryKind.INCOME), "")

    private fun lines(items: List<PickItem>) = items.map { item ->
        when (item) {
            is PickItem.Header -> "# ${item.title}"
            is PickItem.Gap -> "gap"
            is PickItem.Row -> item.title
        }
    }

    @Test
    fun `WHEN a category has no subcategories EXPECT no header over it`() {
        // Prepare
        val expected = listOf("Аренда", "Связь", "# Еда", "Кафе", "Рынок", "Без подкатегории")

        // Do
        val actual = lines(CategoryAllState(nodes = nodes(expenses)).items(emptyMap(), selected = null) {})

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN categories have no subcategories EXPECT them in one card`() {
        // Prepare
        val expected = listOf(RowPlace.of(0, 2), RowPlace.of(1, 2))

        // Do
        val items = CategoryAllState(nodes = nodes(expenses)).items(emptyMap(), selected = null) {}
        val actual = items.takeWhile { it is PickItem.Row }.map { (it as PickItem.Row).place }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the row of a whole group is touched EXPECT the group chosen`() {
        // Prepare
        val picked = mutableListOf<CategoryId>()
        val expected = listOf(id(2))

        // Do
        val items = CategoryAllState(nodes = nodes(expenses)).items(emptyMap(), selected = null) { picked += it }
        (items.last() as PickItem.Row).onPick()

        // Check
        assertEquals(expected, picked.toList())
    }

    @Test
    fun `WHEN an income can be a refund EXPECT the envelopes under a header of their own`() {
        // Prepare
        val income = listOf(category(6, "Зарплата", kind = CategoryKind.INCOME))
        val expected = listOf("Зарплата", "# Возврат в конверт", "Аренда", "Связь", "# Еда", "Кафе", "Рынок", "Без подкатегории")

        // Do
        val actual = lines(CategoryAllState(nodes = nodes(income), refundNodes = nodes(expenses)).items(emptyMap(), selected = null) {})

        // Check
        assertEquals(expected, actual)
    }
}
