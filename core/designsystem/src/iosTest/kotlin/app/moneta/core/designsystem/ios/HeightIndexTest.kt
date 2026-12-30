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
        assertEquals(170f, index.placeOnEdge(index = 4, room = 120f, wanted = 160f))
    }

    @Test
    fun `finds the item at a height`() {
        val index = index("a", "b", "c")

        assertEquals(0, index.indexAt(49.0))
        assertEquals(1, index.indexAt(50.0))
        assertEquals(2, index.indexAt(1_000.0))
    }

    @Test
    fun `a list stops with the keypad between two items`() {
        val index = index("a", "b", "c", "d", "e", "f")

        assertEquals(30f, index.placeOnEdge(index = 1, room = 120f, wanted = 10f))
        assertEquals(80f, index.placeOnEdge(index = 2, room = 120f, wanted = 70f))
    }

    @Test
    fun `a list on an edge does not move and the asked item stays seen`() {
        val index = index("a", "b", "c", "d", "e", "f")

        assertEquals(0f, index.placeOnEdge(index = 0, room = 151f, wanted = 0f))
        assertEquals(30f, index.placeOnEdge(index = 1, room = 120f, wanted = 50f))
    }

    @Test
    fun `the end of a list and an item higher than the room are left as they are`() {
        val index = index("a", "b", "c", "d", "e", "f")

        assertEquals(180f, index.placeOnEdge(index = 5, room = 120f, wanted = 200f))
        assertEquals(55f, index.placeOnEdge(index = 1, room = 40f, wanted = 55f))
        assertEquals(0f, index.placeOnEdge(index = 5, room = 400f, wanted = 0f))
    }

    @Test
    fun `items grow just enough for the room to end between two of them`() {
        val index = index("a", "b", "c", "d", "e", "f")

        assertEquals(5f, index.growth(room = 160f, now = 0f, limits = -6f..6f) { it > 0 })
        assertEquals(-4f, index.growth(room = 192f, now = 0f, limits = -6f..6f) { it > 1 })
        assertEquals(7f, index.growth(room = 160f, now = 2f, limits = -8f..8f) { it > 0 })
        assertNull(index.growth(room = 75f, now = 0f, limits = -6f..6f) { true })
    }
}
