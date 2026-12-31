package app.moneta.feature.operations.entry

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

private const val TITLE = "Изменить операцию"

@OptIn(InternalComposeUiApi::class)
class EntryHeaderTest {
    @get:Rule
    val swing = SwingThreadRule()

    private fun cut(width: Int): Boolean {
        val scene = ImageComposeScene(width = width, height = 64, density = Density(1f)) {
            MonetaTheme(darkTheme = false) { EntryHeader(TITLE, onClose = {}, dateChip = "Сегодня") }
        }
        return scene.use {
            repeat(3) { frame -> it.render(frame * 16_000_000L) }
            fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
            val title = it.semanticsOwners.flatMap { owner -> walk(owner.unmergedRootSemanticsNode) }
                .first { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == TITLE } == true }
            val layouts = mutableListOf<TextLayoutResult>()
            title.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            layouts.single().let { it.isLineEllipsized(0) || it.getLineEnd(0, visibleEnd = true) < TITLE.length }
        }
    }

    @Test
    fun `WHEN the title has no room beside the date EXPECT it smaller and whole`() {
        // Prepare
        val expected = listOf(false, false)

        // Do
        val actual = listOf(375, 360).map(::cut)

        // Check
        assertEquals(expected, actual)
    }
}
