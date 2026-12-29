package app.moneta.core.designsystem.ios

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
    fun `finds the item at a height`() {
        val index = index("a", "b", "c")

        assertEquals(0, index.indexAt(49.0))
        assertEquals(1, index.indexAt(50.0))
        assertEquals(2, index.indexAt(1_000.0))
    }
}
