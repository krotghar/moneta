package app.moneta.feature.operations.ios

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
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

    private val expenses = listOf(
        category(1, "Аренда"), category(2, "Вещи"), category(3, "Еда"), category(4, "Кафе", parent = 3), category(5, "Рынок", parent = 3), category(6, "Связь"),
    )

    private fun nodes(categories: List<Category>, query: String = "") = CategoryTree.build(categories, setOf(CategoryKind.EXPENSE, CategoryKind.INCOME), query)

    private fun read(items: List<PickItem>) = items.map { item ->
        when (item) {
            is PickItem.Header -> "# ${item.title}"
            is PickItem.Gap -> "-"
            is PickItem.Row -> when (item.level) {
                PickLevel.Plain -> item.title
                PickLevel.Group -> "[${item.title}]"
                PickLevel.Child -> "  ${item.title}"
            }
        }
    }

    @Test
    fun `WHEN categories are listed EXPECT neighbours in one card and a group first in its own`() {
        // Prepare
        val expected = listOf("Аренда", "Вещи", "-", "[Еда]", "  Кафе", "  Рынок", "-", "Связь")

        // Do
        val actual = read(CategoryAllState(nodes = nodes(expenses)).items(emptyMap(), selected = null) {})

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a search leaves one subcategory EXPECT its group over it`() {
        // Prepare
        val expected = listOf("[Еда]", "  Рынок")

        // Do
        val actual = read(CategoryAllState(nodes = nodes(expenses, "рын")).items(emptyMap(), selected = null) {})

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the row of a group is touched EXPECT the group chosen and marked`() {
        // Prepare
        val picked = mutableListOf<CategoryId>()
        val expected = listOf(id(3)) to listOf("Еда")

        // Do
        val rows = CategoryAllState(nodes = nodes(expenses)).items(emptyMap(), selected = id(3)) { picked += it }.filterIsInstance<PickItem.Row>()
        rows.first { it.level == PickLevel.Group }.onPick()
        val actual = picked.toList() to rows.filter { it.checked }.map { it.title }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an income can be a refund EXPECT the envelopes apart under a header`() {
        // Prepare
        val income = listOf(category(7, "Зарплата", kind = CategoryKind.INCOME))
        val expected = listOf("Зарплата", "# Возврат в конверт", "Аренда", "Вещи", "-", "[Еда]", "  Кафе", "  Рынок", "-", "Связь")

        // Do
        val actual = read(CategoryAllState(nodes = nodes(income), refundNodes = nodes(expenses)).items(emptyMap(), selected = null) {})

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelopes are counted EXPECT all the money of a group at it though a search hides a part`() {
        // Prepare
        fun drams(amount: Long) = Money(amount * 100, CurrencyCode("AMD"))
        val left = mapOf(id(3) to drams(0), id(4) to drams(-10), id(5) to drams(28)).mapKeys { it.key.value.toString() }
        val expected = listOf("Еда" to drams(18), "Рынок" to drams(28)).map { (name, money) -> name to formatAmount(money, AmountSign.Auto) }

        // Do
        val actual = CategoryAllState(nodes = nodes(expenses, "рын"), categories = expenses).items(left, selected = null) {}
            .filterIsInstance<PickItem.Row>().map { it.title to it.value }

        // Check
        assertEquals(expected, actual)
    }
}
