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
}
