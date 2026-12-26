package app.moneta.core.designsystem.component

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

private val height = 800.dp

class WideSizeTest {

    @Test
    fun `WHEN the width is on a threshold or one dp below it EXPECT the step of its side`() {
        // Prepare
        val widths = listOf(839.dp, 840.dp, 1199.dp, 1200.dp, 1399.dp, 1400.dp, 1799.dp, 1800.dp)
        val expected = listOf(
            null, WideSize.Compact, WideSize.Compact, WideSize.Medium,
            WideSize.Medium, WideSize.Large, WideSize.Large, WideSize.ExtraLarge,
        )

        // Do
        val actual = widths.map { WindowLayout(it, height).size }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window is one dp lower than 480 EXPECT no step`() {
        // Prepare
        val expected = null

        // Do
        val actual = WindowLayout(1920.dp, 479.dp).size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window is 480 high EXPECT the step of its width`() {
        // Prepare
        val expected = WideSize.ExtraLarge

        // Do
        val actual = WindowLayout(1920.dp, 480.dp).size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the steps are read EXPECT the widths of the side panel and the card`() {
        // Prepare
        val expected = listOf(
            Triple(64.dp, 340.dp, true),
            Triple(204.dp, 296.dp, false),
            Triple(224.dp, 324.dp, false),
            Triple(252.dp, 380.dp, false),
        )

        // Do
        val actual = WideSize.entries.map { Triple(it.sidebarWidth, it.cardWidth, it.cardOverlays) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN worked with a mouse EXPECT the height as asked`() {
        // Prepare
        val expected = 36.dp

        // Do
        val actual = denseHeight(36.dp, touch = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN worked with a finger EXPECT the height raised to 44`() {
        // Prepare
        val expected = listOf(44.dp, 52.dp)

        // Do
        val actual = listOf(36.dp, 52.dp).map { denseHeight(it, touch = true) }

        // Check
        assertEquals(expected, actual)
    }
}
