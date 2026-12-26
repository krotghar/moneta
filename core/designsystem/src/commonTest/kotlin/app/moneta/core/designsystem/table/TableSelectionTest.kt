package app.moneta.core.designsystem.table

import kotlin.test.Test
import kotlin.test.assertEquals

class TableSelectionTest {

    private fun rows(vararg keys: String, groups: Set<String> = emptySet()) =
        TableRows(keys.size, { keys[it] }, { keys[it] !in groups })

    private val rows = rows("a", "b", "group", "c", "d", groups = setOf("group"))

    private val start = TableSelection<String>()

    @Test
    fun `WHEN a row is focused after marking EXPECT the marks kept`() {
        // Prepare
        val expected = "c" to setOf("a")

        // Do
        val selection = start.toggle(rows, "a").focus(rows, "c")
        val actual = selection.current to selection.marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a range is extended over a group EXPECT the group not marked`() {
        // Prepare
        val expected = setOf("a", "b", "c")

        // Do
        val actual = start.focus(rows, "a").extend(rows, "c").marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a range shrinks EXPECT the rows left out unmarked and earlier marks kept`() {
        // Prepare
        val expected = setOf("d", "a", "b")

        // Do
        val actual = start.toggle(rows, "d").toggle(rows, "a").extend(rows, "c").extend(rows, "b").marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a group is toggled EXPECT it current and not marked`() {
        // Prepare
        val expected = "group" to emptySet<String>()

        // Do
        val selection = start.toggle(rows, "group")
        val actual = selection.current to selection.marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the menu opens on an unmarked row EXPECT the other marks dropped`() {
        // Prepare
        val expected = emptySet<String>()

        // Do
        val actual = start.toggle(rows, "a").menu(rows, "c").marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the menu opens on a marked row EXPECT the marks kept`() {
        // Prepare
        val expected = setOf("a", "c")

        // Do
        val actual = start.toggle(rows, "a").toggle(rows, "c").menu(rows, "a").marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN moving past the last row EXPECT the last row`() {
        // Prepare
        val expected = "d"

        // Do
        val actual = start.focus(rows, "c").move(rows, 20, extend = false).current

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN moving to the ends EXPECT the first and the last row`() {
        // Prepare
        val expected = "a" to "d"

        // Do
        val selection = start.focus(rows, "c")
        val actual = selection.move(rows, Int.MIN_VALUE, false).current to selection.move(rows, Int.MAX_VALUE, false).current

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the current row is gone EXPECT down to take the row in its place`() {
        // Prepare
        val after = rows("a", "c", "d")
        val selection = start.focus(rows, "b").retain(after)
        val expected = "c" to "a"

        // Do
        val actual = selection.move(after, 1, false).current to selection.move(after, -1, false).current

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the list is empty EXPECT a move to change nothing`() {
        // Prepare
        val selection = start.focus(rows, "b")
        val expected = selection

        // Do
        val actual = selection.move(rows(), 1, extend = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN marked rows leave the list EXPECT their marks dropped`() {
        // Prepare
        val expected = setOf("c")

        // Do
        val actual = start.toggle(rows, "a").toggle(rows, "c").retain(rows("c", "d")).marked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all are marked EXPECT every row but the groups`() {
        // Prepare
        val expected = setOf("a", "b", "c", "d")

        // Do
        val actual = start.markAll(rows).marked

        // Check
        assertEquals(expected, actual)
    }
}
