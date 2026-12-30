package app.moneta.feature.categories.ios

import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.tag.TagId
import app.moneta.feature.categories.logic.CategoriesTree
import app.moneta.feature.categories.logic.CategorySegment
import app.moneta.feature.categories.logic.PayeeRowUi
import app.moneta.feature.categories.logic.cafe
import app.moneta.feature.categories.logic.cafeExpenseOne
import app.moneta.feature.categories.logic.food
import app.moneta.feature.categories.logic.gift
import app.moneta.feature.categories.logic.oldCategory
import app.moneta.feature.categories.logic.transport
import app.moneta.feature.categories.state.CategoriesState
import app.moneta.feature.categories.state.DirectoryState
import app.moneta.feature.categories.state.TagEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val asked = mutableListOf<String>()

private val actions = CategoryActions(
    open = {}, add = {}, archive = { asked += it.name }, unarchive = {}, delete = {}, openTag = {}, hideTag = { _, _ -> }, deleteTag = {}, toggleArchive = {},
)

private fun state(categories: List<Category>, open: Boolean = false): CategoriesState {
    val tree = CategoriesTree.build(categories, listOf(cafeExpenseOne), CategorySegment.Expenses)
    return CategoriesState(isLoading = false, groups = tree.groups, archived = tree.archived, archiveOpen = open)
}

/** The list as the eye sees it: `[` and `]` are the ends of a card. */
private fun lines(items: List<CategoryItem>) = items.mapNotNull { item ->
    when (item) {
        is CategoryItem.Title -> "# ${item.name}"
        is CategoryItem.Row -> (if (item.place.first) "[" else "") + item.title + (if (item.place.last) "]" else "")
        is CategoryItem.Empty -> item.title
        is CategoryItem.Gap, CategoryItem.Segments -> null
    }
}

class CategoryItemsTest {

    @Test
    fun `WHEN a group stands among plain categories EXPECT its children in a titled card and the plain ones in their own`() {
        // Prepare
        val first = gift.copy(id = CategoryId(Uuid.random()), name = "Animals")
        val expected = listOf("[Animals]", "# ${food.name}", "[${cafe.name}]", "[${gift.name}", "${transport.name}]", "[Архив · 1]")

        // Do
        val actual = lines(categoryItems(state(listOf(transport, cafe, food, first, gift, oldCategory)), DirectoryState(), actions))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the archive is open EXPECT its categories under it`() {
        // Prepare
        val expected = listOf("[${gift.name}]", "[Архив: свернуть]", "[${oldCategory.name}]")

        // Do
        val actual = lines(categoryItems(state(listOf(gift, oldCategory), open = true), DirectoryState(), actions))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN items are laid out EXPECT keys without repeats`() {
        // Prepare
        val items = categoryItems(state(listOf(transport, cafe, food, gift, oldCategory), open = true), DirectoryState(), actions)
        val expected = items.size

        // Do
        val actual = items.map { it.key }.toSet().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a category is archived from its menu EXPECT a question about it and an archived one brought back at once`() {
        // Prepare
        val rows = categoryItems(state(listOf(gift, oldCategory), open = true), DirectoryState(), actions).filterIsInstance<CategoryItem.Row>()
        val expected = listOf("Изменить", "В архив") to listOf("Изменить", "Вернуть из архива")

        // Do
        val actual = rows.first { it.title == gift.name }.actions.map { it.title } to rows.first { it.title == oldCategory.name }.actions.map { it.title }
        rows.first { it.title == gift.name }.actions.last().run()

        // Check
        assertEquals(expected, actual)
        assertEquals(listOf(gift.name), asked.toList())
        asked.clear()
    }

    @Test
    fun `WHEN tags are listed EXPECT the hidden ones folded and only an unused one deleted`() {
        // Prepare
        fun tag(name: String, archived: Boolean, count: Int) = TagEntry(TagId(Uuid.random()), name, archived, count)
        val tags = CategoriesState(isLoading = false, segment = CategorySegment.Tags, tags = listOf(tag("дача", false, 3), tag("отпуск", false, 0), tag("старое", true, 1)))
        val expected = listOf("[#дача", "#отпуск]", "[Скрытые · 1]") to listOf("#отпуск")

        // Do
        val items = categoryItems(tags, DirectoryState(), actions)
        val actual = lines(items) to items.filterIsInstance<CategoryItem.Row>().filter { row -> row.actions.any { it.title == "Удалить" } }.map { it.title }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are no categories EXPECT one phrase`() {
        // Prepare
        val expected = listOf("Категорий пока нет")

        // Do
        val actual = lines(categoryItems(state(emptyList()), DirectoryState(), actions))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payees are merged EXPECT the question to say what moves`() {
        // Prepare
        fun payee(name: String, operations: Int, rules: Int) = PayeeRowUi(PayeeId(Uuid.random()), name, "", operations, rules, null)
        val expected = listOf(
            "Объединить «Сас» с «SAS»? Перейдут: 2 операции, 1 регулярный платёж.",
            "Объединить «Новый» с «SAS»?",
        )

        // Do
        val actual = listOf(mergeQuestion(payee("Сас", 2, 1), payee("SAS", 5, 0)), mergeQuestion(payee("Новый", 0, 0), payee("SAS", 5, 0)))

        // Check
        assertEquals(expected, actual)
    }
}
