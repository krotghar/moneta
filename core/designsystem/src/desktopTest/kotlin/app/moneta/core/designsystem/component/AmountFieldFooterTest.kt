package app.moneta.core.designsystem.component

import androidx.compose.foundation.layout.width
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

// Glued as formatted amounts are.
private const val OWED = "Мне должны 1\u2060458\u2060900,10\u00A0֏"
private const val AFTER = "станет 2\u2060917\u2060800,20\u00A0֏"

@OptIn(InternalComposeUiApi::class)
class AmountFieldFooterTest {
    @get:Rule
    val swing = SwingThreadRule()

    /** Whether the footer pair of a field [width] dp wide stands in one line, and whether any of it is cut. */
    private fun drawn(width: Int): Pair<Boolean, Boolean> {
        val scene = ImageComposeScene(width = 700, height = 300, density = Density(1f)) {
            MonetaTheme(darkTheme = false) {
                AmountField("15", "AMD", "Даёте в долг", Modifier.width(width.dp), footer = OWED, footerEnd = AFTER, footerWraps = true)
            }
        }
        return scene.use {
            repeat(3) { frame -> it.render(frame * 16_000_000L) }
            fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
            val nodes = it.semanticsOwners.flatMap { owner -> walk(owner.unmergedRootSemanticsNode) }
            val pair = listOf("Мне должны", "станет").map { start ->
                nodes.first { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text.startsWith(start) } == true }
            }
            val cut = pair.any { node ->
                val layouts = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                layouts.single().let { layout -> layout.hasVisualOverflow || layout.isLineEllipsized(0) }
            }
            (pair[0].boundsInWindow.top == pair[1].boundsInWindow.top) to cut
        }
    }

    @Test
    fun `WHEN the footer pair has no room in one line EXPECT it in two and whole`() {
        // Prepare
        val expected = listOf(true to false, false to false)

        // Do
        val actual = listOf(640, 324).map(::drawn)

        // Check
        assertEquals(expected, actual)
    }

    private fun height(envelope: String): Int {
        var height = 0
        val scene = ImageComposeScene(width = 700, height = 300, density = Density(1f)) {
            MonetaTheme(darkTheme = false) {
                AmountField("15", "AMD", "Сумма расхода", Modifier.width(324.dp).onSizeChanged { height = it.height }, footer = envelope, footerEnd = "−58 570 ֏")
            }
        }
        scene.use { repeat(3) { frame -> it.render(frame * 16_000_000L) } }
        return height
    }

    @Test
    fun `WHEN the envelope has a long name EXPECT the card as high as with a short one`() {
        // Prepare
        val expected = height("конверт «Кафе»")

        // Do
        val actual = height("конверт «Коммунальные услуги и ремонт квартиры на Абовяна» · перерасход")

        // Check
        assertEquals(expected, actual)
    }
}
