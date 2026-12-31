package app.moneta.core.designsystem.component

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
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

private const val LABEL = "Общая карта на каждый день"

@OptIn(InternalComposeUiApi::class)
class FilterChipTest {
    @get:Rule
    val swing = SwingThreadRule()

    /** Of the text with [part] in [content]: its width and whether it ends with an ellipsis. */
    private fun drawn(vararg parts: String, content: @Composable () -> Unit): List<Pair<Int, Boolean>> {
        val scene = ImageComposeScene(width = 600, height = 100, density = Density(1f)) { MonetaTheme(darkTheme = false) { content() } }
        return scene.use {
            repeat(3) { frame -> it.render(frame * 16_000_000L) }
            fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
            val nodes = it.semanticsOwners.flatMap { owner -> walk(owner.unmergedRootSemanticsNode) }
            parts.map { part ->
                val node = nodes.first { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { text -> part in text.text } == true }
                val layouts = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                node.size.width to layouts.single().let { it.isLineEllipsized(0) || it.getLineEnd(0, visibleEnd = true) < it.layoutInput.text.length }
            }
        }
    }

    @Test
    fun `WHEN a chip stands in a scrolled row EXPECT its label whole`() {
        // Prepare
        val expected = drawn(LABEL) { MtFilterChip(LABEL, selected = false, onClick = {}, dropdown = true) }

        // Do
        val actual = drawn(LABEL) {
            Row(Modifier.width(100.dp).horizontalScroll(rememberScrollState())) { MtFilterChip(LABEL, selected = false, onClick = {}, dropdown = true) }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a shrinking chip has no room EXPECT an ellipsis and the arrow`() {
        // Prepare
        // Of 120: the padding of a compact chip is 12, its arrow 16.
        val expected = true to true

        // Do
        val (width, cut) = drawn(LABEL) {
            Box(Modifier.width(120.dp)) { MtFilterChip(LABEL, selected = false, onClick = {}, dropdown = true, compact = true, shrinks = true) }
        }.single()
        val actual = (width in 1..120 - 12 - 16) to cut

        // Check
        assertEquals(expected, actual)
    }
}
