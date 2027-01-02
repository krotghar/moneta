package app.moneta.core.designsystem.component

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals

private val Food = MtMenuEntry.Header("Еда")
private val Cafe = MtMenuEntry.Item("Кафе", keywords = "Еда вне дома") {}
private val Taxi = MtMenuEntry.Item("Такси", keywords = "Транспорт") {}
private val Entries = listOf(Food, Cafe, MtMenuEntry.Divider, Taxi)
private val Window = IntSize(1000, 600)
private val Content = IntSize(240, 300)

class MenuTest {

    private fun place(anchor: IntRect, content: IntSize = Content, keep: Boolean? = null) =
        menuPlace(anchor, Window, content, gap = 4, margin = 8, keep = keep)

    @Test
    fun `WHEN nothing is asked EXPECT all the entries`() {
        // Prepare
        val expected = Entries

        // Do
        val actual = menuEntries(Entries, " ")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the query matches the keywords in another case EXPECT only that item`() {
        // Prepare
        val expected: List<MtMenuEntry> = listOf(Taxi)

        // Do
        val actual = menuEntries(Entries, "ТРАНС")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a group only stands over what was found EXPECT Enter to take what was found`() {
        // Prepare
        val food = MtMenuEntry.Item("Еда", heads = true, alias = "Еда, без подкатегории") {}
        val cafe = MtMenuEntry.Item("Кафе", keywords = "Еда", indented = true) {}
        val expected = listOf("Кафе", "Кафе", "Еда")

        // Do
        val actual = listOf("каф", "кафе еда", "еда").map { query ->
            val items = menuEntries(listOf(food, cafe), query).filterIsInstance<MtMenuEntry.Item>()
            items[menuBest(items, query)].text
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a subcategory is named as its group EXPECT Enter to take the subcategory`() {
        // Prepare
        val group = MtMenuEntry.Item("Транспорт", heads = true, alias = "Транспорт, без подкатегории") {}
        val child = MtMenuEntry.Item("Транспорт", keywords = "Транспорт", indented = true) {}
        val expected = 1

        // Do
        val actual = menuBest(listOf(group, child), "транспорт")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN search leaves subcategories of a group that is an item EXPECT it above them`() {
        // Prepare
        val food = MtMenuEntry.Item("Еда", heads = true) {}
        val cafe = MtMenuEntry.Item("Кафе", keywords = "Еда", indented = true) {}
        val car = MtMenuEntry.Item("Транспорт", heads = true) {}
        val fuel = MtMenuEntry.Item("Топливо", keywords = "Транспорт", indented = true) {}
        val entries = listOf(food, cafe, car, fuel)
        val expected: List<List<MtMenuEntry>> = listOf(listOf(food, cafe), listOf(food, cafe), listOf(car, fuel))

        // Do
        val actual = listOf("каф", "еда", "топ").map { menuEntries(entries, it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN items of a group match EXPECT the header of the group above them and no header of an empty one`() {
        // Prepare
        val food = MtMenuEntry.Header("Еда", group = true)
        val whole = MtMenuEntry.Item("Вся группа", keywords = "Еда", indented = true) {}
        val cafe = MtMenuEntry.Item("Кафе", keywords = "Еда", indented = true) {}
        val car = MtMenuEntry.Header("Транспорт", group = true)
        val fuel = MtMenuEntry.Item("Топливо", keywords = "Транспорт", indented = true) {}
        val gift = MtMenuEntry.Item("Кафтан") {}
        val expected: List<MtMenuEntry> = listOf(food, cafe, gift)

        // Do
        val actual = menuEntries(listOf(food, whole, cafe, car, fuel, gift), "каф")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the name of a group is asked EXPECT Enter on the whole group`() {
        // Prepare
        val outside = MtMenuEntry.Item("Еда вне дома", keywords = "Еда", indented = true) {}
        val whole = MtMenuEntry.Item("Вся группа", keywords = "Еда", indented = true, alias = "Еда, вся группа") {}
        val expected = 1

        // Do
        val actual = menuBest(listOf(outside, whole), "еда")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN stepping past the last item EXPECT the cursor to stay on it`() {
        // Prepare
        val expected = 2

        // Do
        val actual = menuStep(cursor = 2, delta = 1, count = 3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN stepping up from nothing EXPECT the last item`() {
        // Prepare
        val expected = 2

        // Do
        val actual = menuStep(cursor = -1, delta = -1, count = 3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the menu fits below EXPECT it under the anchor`() {
        // Prepare
        val expected = MenuPlace(IntOffset(100, 74), above = false)

        // Do
        val actual = place(IntRect(100, 40, 200, 70))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the menu does not fit below EXPECT it above the anchor`() {
        // Prepare
        val expected = MenuPlace(IntOffset(100, 196), above = true)

        // Do
        val actual = place(IntRect(100, 500, 200, 530))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the anchor is at the right edge EXPECT the menu inside the window`() {
        // Prepare
        val expected = MenuPlace(IntOffset(752, 74), above = false)

        // Do
        val actual = place(IntRect(950, 40, 990, 70))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a menu above gets shorter EXPECT it to stay above`() {
        // Prepare
        val expected = MenuPlace(IntOffset(100, 446), above = true)

        // Do
        val actual = place(IntRect(100, 500, 200, 530), content = IntSize(240, 50), keep = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN neither side has room for the whole menu EXPECT the height of the roomier one`() {
        // Prepare
        val expected = 318

        // Do
        val actual = menuMaxHeight(IntRect(0, 330, 10, 360), windowHeight = 600, gap = 4, margin = 8, limit = 420)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the keyboard leaves no room below the anchor EXPECT the menu above it`() {
        // Prepare
        val expected = MenuPlace(IntOffset(100, 22), above = true)

        // Do
        val actual = menuPlace(IntRect(100, 226, 200, 256), Window, IntSize(240, 200), gap = 4, margin = 8, keep = null, keyboard = 300)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the anchor is under the keyboard EXPECT the menu just above the keyboard`() {
        // Prepare
        val expected = MenuPlace(IntOffset(100, 92), above = true)

        // Do
        val actual = menuPlace(IntRect(100, 500, 200, 530), Window, IntSize(240, 200), gap = 4, margin = 8, keep = null, keyboard = 300)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the keyboard leaves little on both sides EXPECT all the height above the keyboard`() {
        // Prepare
        val expected = 284

        // Do
        val actual = menuMaxHeight(IntRect(0, 130, 10, 160), windowHeight = 600, gap = 4, margin = 8, limit = 420, keyboard = 300, least = 240)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the query is a part of a group name too EXPECT the item named by it ahead of the ones of the group`() {
        // Prepare
        fun item(text: String, group: String = "") = MtMenuEntry.Item(text, keywords = group) {}
        val items = listOf(item("Такси", "Транспорт"), item("Транспорт, без подкатегории", "Транспорт"), item("Бензин", "Транспорт"), item("Спорт"))
        val expected = "Спорт"

        // Do
        val actual = items[menuBest(items, "спорт")].text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN items match in different ways EXPECT the start then a word then a part then the group`() {
        // Prepare
        fun item(text: String, group: String = "") = MtMenuEntry.Item(text, keywords = group) {}
        val ranked = listOf(item("Каршеринг"), item("Новая карта"), item("Чекарня"), item("Обед", "Карманные"))
        val expected = listOf("Каршеринг", "Новая карта", "Чекарня", "Обед")

        // Do
        val actual = List(ranked.size) { skipped ->
            val left = ranked.drop(skipped).asReversed()
            left[menuBest(left, "кар")].text
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an item is named exactly by the query EXPECT it above its group and the hint above the list`() {
        // Prepare
        fun item(text: String, group: String = "") = MtMenuEntry.Item(text, keywords = group) {}
        val items = listOf(
            item("Такси", "Транспорт"),
            item("Спорт, без подкатегории", "Спорт"), item("Бассейн", "Спорт"), item("Спорт", "Здоровье"),
            item("Транспорт, без подкатегории", "Транспорт"), item("Такси", "Транспорт"), item("Транспорт", "Транспорт"),
        )
        val expected = listOf(items[3], items[6])

        // Do
        val actual = listOf(" спорт ", "ТРАНСПОРТ").map { items[menuBest(items, it)] }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the query is the name of a group with money of its own EXPECT it above a longer name that comes first`() {
        // Prepare
        val items = listOf("Еда в поездке", "Еда, без подкатегории").map { MtMenuEntry.Item(it, keywords = "Еда") {} }
        val expected = "Еда, без подкатегории"

        // Do
        val actual = items[menuBest(items, "еда")].text

        // Check
        assertEquals(expected, actual)
    }
}
