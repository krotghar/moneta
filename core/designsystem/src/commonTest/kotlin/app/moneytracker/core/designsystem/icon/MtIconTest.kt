package app.moneytracker.core.designsystem.icon

import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertEquals

class MtIconTest {

    @Test
    fun `WHEN layout is narrower than the box EXPECT it centred horizontally with baseline on the bottom edge`() {
        // Prepare
        val expected = Offset(x = 2f, y = 4f)

        // Do
        val actual = glyphTopLeft(boxWidthPx = 48f, boxHeightPx = 48f, layoutWidthPx = 44f, firstBaselinePx = 44f)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN layout is wider than the box EXPECT negative horizontal offset`() {
        // Prepare
        val expected = Offset(x = -3f, y = -10f)

        // Do
        val actual = glyphTopLeft(boxWidthPx = 24f, boxHeightPx = 24f, layoutWidthPx = 30f, firstBaselinePx = 34f)

        // Check
        assertEquals(expected, actual)
    }
}
