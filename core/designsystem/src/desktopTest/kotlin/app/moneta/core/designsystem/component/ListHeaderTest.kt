package app.moneta.core.designsystem.component

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

private const val TITLE = "Ждут «Провести» · 12"
private const val TOTAL = "−1 458 900 ֏"

@OptIn(InternalComposeUiApi::class)
class ListHeaderTest {
    @get:Rule
    val swing = SwingThreadRule()

    @Test
    fun `WHEN the header is stacked at a large font EXPECT the count whole and the sum under it`() {
        // Prepare
        val scene = ImageComposeScene(width = 360, height = 400, density = Density(1f, 2f)) {
            MonetaTheme(darkTheme = false) { ListHeader(TITLE, icon = "expand_less", trailing = TOTAL, planned = true, stacked = true) }
        }
        val expected = listOf(false, false, true)

        // Do
        val actual = scene.use {
            repeat(3) { frame -> it.render(frame * 16_000_000L) }
            fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
            val nodes = it.semanticsOwners.flatMap { owner -> walk(owner.unmergedRootSemanticsNode) }
            val (title, total) = listOf("Ждут", "458").map { part ->
                nodes.first { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { text -> part in text.text } == true }
            }
            fun cut(node: SemanticsNode): Boolean {
                val layouts = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                return layouts.single().let { layout -> layout.getLineEnd(layout.lineCount - 1, visibleEnd = true) < layout.layoutInput.text.length }
            }
            listOf(cut(title), cut(total), total.boundsInWindow.top >= title.boundsInWindow.bottom)
        }

        // Check
        assertEquals(expected, actual)
    }
}
