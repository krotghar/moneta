package app.moneta.core.designsystem.content

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.moneta.core.designsystem.component.BudgetAlertRow
import app.moneta.core.designsystem.component.BudgetAlertTone
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

private const val TITLE = "128 операций без категории · −12 458 900,10 ֏"

@OptIn(InternalComposeUiApi::class)
class AlertContentTest {
    @get:Rule
    val swing = SwingThreadRule()

    /** The lines of the title of a one-line plate 360 dp wide at [fontScale], and whether any of it is cut. */
    private fun drawn(fontScale: Float): Pair<Int, Boolean> {
        val scene = ImageComposeScene(width = 360, height = 400, density = Density(1f, fontScale)) {
            MonetaTheme(darkTheme = false) { BudgetAlertRow(TITLE, BudgetAlertTone.Todo, onClick = {}, singleLine = true) }
        }
        return scene.use {
            // The text that does not fit wraps a frame after it is measured.
            repeat(3) { frame -> it.render(frame * 16_000_000L) }
            fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
            val title = it.semanticsOwners.flatMap { owner -> walk(owner.unmergedRootSemanticsNode) }
                .first { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { text -> "категории" in text.text } == true }
            val layouts = mutableListOf<TextLayoutResult>()
            title.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            layouts.single().let { layout -> minOf(layout.lineCount, 2) to layout.didOverflowWidth }
        }
    }

    @Test
    fun `WHEN the text of a one-line plate does not fit a large font EXPECT it wrapped and whole`() {
        // Prepare
        val expected = listOf(1 to false, 2 to false, 2 to false)

        // Do
        val actual = listOf(1f, 1.4f, 2f).map(::drawn)

        // Check
        assertEquals(expected, actual)
    }
}
