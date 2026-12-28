package app.moneta.core.designsystem

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import app.moneta.core.designsystem.chart.BarChart
import app.moneta.core.designsystem.chart.BarGroup
import app.moneta.core.designsystem.chart.LineChart
import app.moneta.core.designsystem.chart.LineSeries
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(InternalComposeUiApi::class)
class ChartHoverTest {
    @get:Rule
    val swing = SwingThreadRule()

    /** Texts on the chart with the pointer at [x], then after it has left. */
    private fun hover(x: Float, type: PointerType, chart: @Composable () -> Unit): Pair<List<String>, List<String>> {
        val scene = ImageComposeScene(400, 200, Density(1f)) { MonetaTheme(darkTheme = false) { chart() } }
        var time = 0L
        fun frames() = repeat(4) {
            time += 16_000_000L
            scene.render(time)
        }
        fun texts(): List<String> {
            fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
            return scene.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
                .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
        }
        try {
            frames()
            scene.sendPointerEvent(PointerEventType.Move, Offset(x, 60f), type = type)
            frames()
            val over = texts()
            scene.sendPointerEvent(PointerEventType.Exit, Offset(x, 60f), type = type)
            frames()
            return over to texts()
        } finally {
            scene.close()
        }
    }

    private val bars: @Composable () -> Unit = {
        BarChart(List(4) { BarGroup("$it", listOf(10L, 5L)) }, listOf(Color.Green, Color.Blue), "bars", tooltip = { Text("group $it") })
    }

    @Test
    fun `WHEN mouse is over a bar EXPECT its tooltip until it leaves`() {
        // Prepare
        val expected = listOf("group 0") to emptyList<String>()

        // Do
        val actual = hover(20f, PointerType.Mouse, bars)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN mouse is over a line EXPECT tooltip of the nearest point until it leaves`() {
        // Prepare
        val expected = listOf("point 0") to emptyList<String>()

        // Do
        val actual = hover(10f, PointerType.Mouse) {
            LineChart(listOf(LineSeries(listOf(1, 2, 3), Color.Blue)), "line", tooltip = { Text("point $it") })
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN finger moves without a press EXPECT no tooltip`() {
        // Prepare
        val expected = emptyList<String>() to emptyList<String>()

        // Do
        val actual = hover(20f, PointerType.Touch, bars)

        // Check
        assertEquals(expected, actual)
    }
}
