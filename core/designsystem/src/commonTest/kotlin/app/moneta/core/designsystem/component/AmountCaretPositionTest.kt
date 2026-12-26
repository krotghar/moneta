package app.moneta.core.designsystem.component

import kotlin.test.Test
import kotlin.test.assertEquals

private const val VALUE = "1\u2006\u2060200"

class AmountCaretPositionTest {

    @Test
    fun `WHEN position after a thousands separator EXPECT it one character earlier on the screen`() {
        // Prepare
        val expected = listOf(1, 2, 3)

        // Do
        val actual = listOf(1, 3, 4).map { toShownPosition(VALUE, it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN position on the screen taken back EXPECT position in the value`() {
        // Prepare
        val expected = listOf(0, 1, 2, 4, 6)

        // Do
        val actual = listOf(0, 1, 2, 3, 5).map { toValuePosition(VALUE, it) }

        // Check
        assertEquals(expected, actual)
    }
}
