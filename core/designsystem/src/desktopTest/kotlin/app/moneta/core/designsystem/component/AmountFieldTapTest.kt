package app.moneta.core.designsystem.component

import androidx.compose.foundation.clickable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

private const val VALUE = "18400"

/** The row of the value of a 390 dp field: the text starts after the padding of 16 dp. */
private val leftEdgeOfAmount = Offset(17f, 56f)
private val emptyPlaceOfField = Offset(250f, 56f)

class AmountFieldTapTest {
    @get:Rule
    val swing = SwingThreadRule()

    private fun tap(at: Offset): Pair<List<Int>, Int> {
        val positions = mutableListOf<Int>()
        var fieldClicks = 0
        ImageComposeScene(width = 390, height = 200, density = Density(1f)) {
            MonetaTheme {
                AmountField(VALUE, "AMD", "Amount", Modifier.clickable { fieldClicks++ }, onCaret = { positions += it })
            }
        }.use { scene ->
            var time = 0L
            fun frame() {
                scene.render(time)
                time += 100_000_000L
            }
            repeat(3) { frame() }
            scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = 1_000)
            frame()
            scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = 1_050)
            repeat(3) { frame() }
        }
        return positions to fieldClicks
    }

    @Test
    fun `WHEN amount tapped at its start EXPECT position zero and the field not clicked`() {
        // Prepare
        val expected = listOf(0) to 0

        // Do
        val actual = tap(leftEdgeOfAmount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN field tapped besides the amount EXPECT the field clicked and no position`() {
        // Prepare
        val expected = emptyList<Int>() to 1

        // Do
        val actual = tap(emptyPlaceOfField)

        // Check
        assertEquals(expected, actual)
    }
}
