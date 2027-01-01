package app.moneta.core.designsystem.content

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.moneta.core.designsystem.component.EnvelopeRow
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals

private const val TITLE = "Подарки родственникам и друзьям на все праздники года"
private const val CAPTION = "осталось с ноября 12 400 000 ֏ · распределено 13 100 000 ֏"

private val money = Money(64_109_990, CurrencyCode("AMD"))
private val amount = formatAmount(money, AmountSign.Auto)
private val row = EnvelopeRowUi(TITLE, CAPTION, null, money, "redeem", CategoryColor.Green)

@OptIn(InternalComposeUiApi::class)
class EnvelopeRowContentTest {
    @get:Rule
    val swing = SwingThreadRule()

    private class Drawn(val bounds: Rect, val cut: Boolean)

    private class Row(val height: Int, val texts: Map<String, Drawn>)

    private fun drawn(stacked: Boolean): Row {
        var height = 0
        val scene = ImageComposeScene(width = 360, height = 600, density = Density(1f)) {
            MonetaTheme(darkTheme = false) { EnvelopeRowContent(row, stacked, Modifier.onSizeChanged { height = it.height }) }
        }
        return scene.use {
            it.render()
            val texts = it.nodes().mapNotNull { node ->
                val text = node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text ?: return@mapNotNull null
                val layouts = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                text to Drawn(node.boundsInWindow, layouts.single().didOverflowWidth)
            }.toMap()
            Row(height, texts)
        }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    /** What is called by a tap [shift] to the side of the middle of the arrow of a group. */
    private fun tappedAtArrow(shift: Float): List<String> {
        val calls = mutableListOf<String>()
        val scene = ImageComposeScene(width = 360, height = 600, density = Density(1f)) {
            MonetaTheme(darkTheme = false) {
                EnvelopeRow(row, onClick = { calls += "row" }, expanded = true, onToggle = { calls += "toggle" })
            }
        }
        scene.use {
            it.render()
            val arrow = it.nodes().first { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Свернуть подкатегории") == true
            }.boundsInWindow
            val at = Offset(arrow.center.x + shift, arrow.center.y)
            listOf(PointerEventType.Press, PointerEventType.Release).forEach { type -> it.sendPointerEvent(type, at) }
            it.render(16_000_000L)
        }
        return calls
    }

    @Test
    fun `WHEN the caption takes several lines EXPECT the amount in the middle of the row`() {
        // Prepare
        val expected = true

        // Do
        val drawn = drawn(stacked = false)
        val actual = abs(drawn.texts.getValue(amount).bounds.center.y - drawn.height / 2f) <= 1f

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the caption and the amount are long EXPECT them whole inside the row`() {
        // Prepare
        val expected = Triple(false, false, true)

        // Do
        val texts = drawn(stacked = false).texts
        val sum = texts.getValue(amount)
        val actual = Triple(texts.getValue(CAPTION).cut, sum.cut, sum.bounds.right <= 360f)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the row is stacked EXPECT the amount under the caption and the name whole`() {
        // Prepare
        val expected = Triple(true, false, false)

        // Do
        val texts = drawn(stacked = true).texts
        val sum = texts.getValue(amount)
        val actual = Triple(sum.bounds.top >= texts.getValue(CAPTION).bounds.bottom, sum.cut, texts.getValue(TITLE).cut)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the arrow of a group is tapped EXPECT only the toggle`() {
        // Prepare
        val expected = listOf("toggle")

        // Do
        val actual = tappedAtArrow(shift = 0f)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tapped beside the sign of the arrow within its touch size EXPECT only the toggle`() {
        // Prepare
        val expected = listOf("toggle")

        // Do
        val actual = tappedAtArrow(shift = 18f)

        // Check
        assertEquals(expected, actual)
    }
}
