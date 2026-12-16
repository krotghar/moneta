package app.moneta.core.designsystem.component

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class WindowLayoutTest {

    @Test
    fun `WHEN the window is 840 by 480 EXPECT wide`() {
        // Prepare
        val expected = true

        // Do
        val actual = WindowLayout(840.dp, 480.dp).isWide

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window is one dp narrower than 840 EXPECT narrow`() {
        // Prepare
        val expected = false

        // Do
        val actual = WindowLayout(839.dp, 800.dp).isWide

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window is one dp lower than 480 EXPECT narrow`() {
        // Prepare
        val expected = false

        // Do
        val actual = WindowLayout(1280.dp, 479.dp).isWide

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a phone is turned to landscape EXPECT narrow`() {
        // Prepare
        val expected = false

        // Do
        val actual = WindowLayout(915.dp, 412.dp).isWide

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a phone is upright EXPECT narrow`() {
        // Prepare
        val expected = false

        // Do
        val actual = WindowLayout(412.dp, 915.dp).isWide

        // Check
        assertEquals(expected, actual)
    }
}
