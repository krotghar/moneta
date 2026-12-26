package app.moneta.core.designsystem.table

import kotlin.test.Test
import kotlin.test.assertEquals

class TableLayoutTest {

    private val columns = listOf(ColumnSpec(20f, 0f, rigid = true), ColumnSpec(100f, 1f), ColumnSpec(100f, 3f), ColumnSpec(80f, 0f))

    private fun slots(total: Float) = columnSlots(total, columns, gap = 10f, start = 5f, end = 15f)

    @Test
    fun `WHEN there is room to spare EXPECT the weighted columns to share it`() {
        // Prepare
        val expected = listOf(20f, 200f, 400f, 80f)

        // Do
        val actual = slots(750f).map { it.width }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the widths are counted EXPECT the columns placed with gaps after the start`() {
        // Prepare
        val expected = listOf(5f, 35f, 245f, 655f)

        // Do
        val actual = slots(750f).map { it.x }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the table is a bit narrow EXPECT only the weighted columns squeezed`() {
        // Prepare
        val expected = listOf(20f, 70f, 70f, 80f)

        // Do
        val actual = slots(290f).map { it.width }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the table is very narrow EXPECT every column but the rigid one squeezed to fit`() {
        // Prepare
        val expected = listOf(20f, 25f, 25f, 40f)

        // Do
        val actual = slots(160f).map { it.width }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the pointer is in a gap EXPECT the nearer column`() {
        // Prepare
        val slots = slots(750f)
        val expected = 1 to 2

        // Do
        val actual = columnAt(slots, 239f, 10f) to columnAt(slots, 241f, 10f)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Tab leaves the last field of a row EXPECT the first field of the next one`() {
        // Prepare
        val expected = CellPosition(3, 1)

        // Do
        val actual = nextEditable(CellPosition(2, 5), 1, rows = 4, editable = listOf(1, 5))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Shift+Tab leaves the first field of a row EXPECT the last field of the one above`() {
        // Prepare
        val expected = CellPosition(1, 5)

        // Do
        val actual = nextEditable(CellPosition(2, 1), -1, rows = 4, editable = listOf(1, 5))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Tab leaves the last field of the table EXPECT no field`() {
        // Prepare
        val expected: CellPosition? = null

        // Do
        val actual = nextEditable(CellPosition(3, 5), 1, rows = 4, editable = listOf(1, 5))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the next rows cannot be edited EXPECT the first cell that can`() {
        // Prepare
        val canEdit = { row: Int, column: Int -> row == 3 && column == 5 }
        val expected = CellPosition(3, 5)

        // Do
        val actual = nextEditable(CellPosition(0, 1), 1, rows = 4, editable = listOf(1, 5), canEdit = canEdit)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one column is searched upwards EXPECT its nearest cell that can be edited`() {
        // Prepare
        val canEdit = { row: Int, _: Int -> row != 2 }
        val expected = CellPosition(1, 5)

        // Do
        val actual = nextEditable(CellPosition(3, 5), -1, rows = 4, editable = listOf(5), canEdit = canEdit)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no cell can be edited EXPECT no field and every row asked once`() {
        // Prepare
        val asked = mutableListOf<Int>()
        val expected: Pair<CellPosition?, List<Int>> = null to (1..4_999).toList()

        // Do
        val found = nextEditable(CellPosition(0, 5), 1, rows = 5_000, editable = listOf(5)) { row, _ ->
            asked += row
            false
        }
        val actual = found to asked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the cache is full EXPECT the oldest entries forgotten`() {
        // Prepare
        val cache = BoundedCache<Int, Int>(8)
        val expected = Triple(7, null, 9)

        // Do
        (1..9).forEach { cache.put(it, it) }
        val actual = Triple(cache.size, cache[2], cache[9])

        // Check
        assertEquals(expected, actual)
    }
}
