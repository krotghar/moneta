package app.moneta.core.designsystem.ios

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HeightIndexTest {
    private data class Row(override val key: String, override val height: Float = 50f) : LinkedItem

    private fun index(vararg keys: String) = HeightIndex().apply { setItems(keys.map { Row(it) }) }

    @Test
    fun `estimates stand in for the items not measured yet`() {
        val index = index("a", "b", "c")

        assertEquals(150.0, index.total)
        assertEquals(100.0, index.top(2))
    }

    @Test
    fun `the first measured item gives its height to the rest of its class`() {
        val index = index("a", "b", "c")

        assertTrue(index.measure(0, 60f))

        assertEquals(180.0, index.total)
    }

    @Test
    fun `a higher item moves only what is below it`() {
        val index = index("a", "b", "c")
        index.measure(0, 50f)

        assertTrue(index.measure(1, 80f))

        assertEquals(50.0, index.top(1))
        assertEquals(130.0, index.top(2))
        assertEquals(180.0, index.total)
        assertFalse(index.measure(1, 80f))
    }

    @Test
    fun `measured heights go with the keys when the items change`() {
        val index = index("a", "b")
        index.measure(0, 50f)
        index.measure(1, 80f)

        index.setItems(listOf(Row("new"), Row("a"), Row("b")))

        assertEquals(100.0, index.top(2))
        assertEquals(180.0, index.total)
    }

    @Test
    fun `rows that grow together take the ones not measured yet with them`() {
        val index = index("a", "b", "c", "d", "e")
        index.measure(0, 50f)
        index.measure(1, 70f)

        index.measure(0, 54f)
        index.measure(1, 74f)

        assertEquals(290.0, index.total)
        assertEquals(170f, index.rest(room = 120f, focused = 4, last = 4, wanted = 160f) { false })
    }

    @Test
    fun `finds the item at a height`() {
        val index = index("a", "b", "c")

        assertEquals(0, index.indexAt(49.0))
        assertEquals(1, index.indexAt(50.0))
        assertEquals(2, index.indexAt(1_000.0))
    }

    /** A card of [rows] with a space before it; the spaces are free to be cut and to spread. */
    private fun card(vararg rows: Float) =
        HeightIndex().apply { setItems(listOf(Row("gap", 10f)) + rows.mapIndexed { i, h -> Row("row$i", h) } + Row("next", 60f)) }

    private fun HeightIndex.fitted(room: Float, last: Int, grown: Float = 0f, spread: Float = 0f) =
        fit(room, last, grown, spread, maxGrow = 12f, maxSpread = 12f, grows = { it > 0 }, spreads = { it == 0 }, free = { it == 0 })

    @Test
    fun `rows grow for the keypad to begin between two of them`() {
        val list = card(60f, 60f, 60f)

        assertEquals(EdgeFit(5f, 0f), list.fitted(room = 205f, last = 1))
    }

    @Test
    fun `the spaces take what the rows cannot`() {
        val list = card(60f, 90f, 60f)

        // The second row ends at 160 and may grow to 184; the space before the card gives the rest.
        assertEquals(EdgeFit(12f, 6f), list.fitted(room = 190f, last = 2))
    }

    @Test
    fun `nothing fits when neither the rows nor the spaces reach the edge`() {
        val list = card(60f, 60f, 100f)

        assertNull(list.fitted(room = 180f, last = 2))
    }

    @Test
    fun `nothing is made smaller for the edge`() {
        val list = card(60f, 60f, 60f)

        assertNull(list.fitted(room = 125f, last = 2))
    }

    @Test
    fun `what is stretched already is not counted twice`() {
        val list = HeightIndex().apply { setItems(listOf(Row("gap", 16f), Row("a", 72f), Row("b", 72f), Row("next", 60f))) }

        assertEquals(EdgeFit(12f, 6f), list.fitted(room = 160f, last = 2, grown = 12f, spread = 6f))
    }

    @Test
    fun `a list that ends over the keypad is left as it is`() {
        val list = card(60f)

        assertEquals(EdgeFit(0f, 0f), list.fitted(room = 400f, last = 1))
    }

    @Test
    fun `a list scrolls the least for the keypad to cut no item and the row to stay seen`() {
        val index = index("a", "b", "c", "d", "e", "f")

        assertEquals(30f, index.rest(room = 120f, focused = 1, last = 2, wanted = 0f) { false })
        assertEquals(80f, index.rest(room = 120f, focused = 2, last = 2, wanted = 70f) { false })
    }

    @Test
    fun `a list on an edge or with the edge in a space does not move`() {
        val index = index("a", "b", "c", "d", "e", "f")

        assertEquals(30f, index.rest(room = 120f, focused = 1, last = 1, wanted = 30f) { false })
        assertEquals(10f, index.rest(room = 120f, focused = 1, last = 1, wanted = 10f) { it == 2 })
    }

    @Test
    fun `what does not fit under the row gives way to the row`() {
        val index = index("a", "b", "c", "d", "e", "f")

        // Two items of fifty do not fit from the top of the third over 80: only the row itself is kept.
        assertEquals(70f, index.rest(room = 80f, focused = 2, last = 3, wanted = 0f) { false })
        assertNull(index.rest(room = 40f, focused = 2, last = 2, wanted = 0f) { false })
    }
}
