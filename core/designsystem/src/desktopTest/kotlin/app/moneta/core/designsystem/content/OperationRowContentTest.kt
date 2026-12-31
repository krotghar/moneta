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
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

private const val TITLE = "Магазин строительных материалов «Дом и сад» на проспекте Маштоца"

private val money = Money(145_890_010, CurrencyCode("AMD"))
private val amount = formatAmount(money, AmountSign.Minus)
private val row = OperationRowUi(TITLE, "Карта Ameria", OperationAvatar.Category("home", CategoryColor.Green), money, AmountKind.Expense)

@OptIn(InternalComposeUiApi::class)
class OperationRowContentTest {
    @get:Rule
    val swing = SwingThreadRule()

    private class Drawn(val left: Float, val top: Float, val right: Float, val bottom: Float, val cut: Boolean)

    private fun drawn(stacked: Boolean): Map<String, Drawn> {
        val scene = ImageComposeScene(width = 360, height = 400, density = Density(1f)) {
            MonetaTheme(darkTheme = false) { OperationRowContent(row, stacked) }
        }
        return scene.use {
            it.render()
            fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
            it.semanticsOwners.flatMap { owner -> walk(owner.unmergedRootSemanticsNode) }.mapNotNull { node ->
                val text = node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text ?: return@mapNotNull null
                val layouts = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                val bounds = node.boundsInWindow
                text to Drawn(bounds.left, bounds.top, bounds.right, bounds.bottom, layouts.single().didOverflowWidth)
            }.toMap()
        }
    }

    @Test
    fun `WHEN name is long and the sum is large EXPECT the sum whole inside the row`() {
        // Prepare
        val expected = false to true

        // Do
        val sum = drawn(stacked = false).getValue(amount)
        val actual = sum.cut to (sum.right <= 360f)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN row is stacked EXPECT the sum under the name in one column with no sign`() {
        // Prepare
        val expected = Triple(true, 0f, 0f)

        // Do
        val texts = drawn(stacked = true)
        val title = texts.getValue(TITLE)
        val sum = texts.getValue(amount)
        val actual = Triple(sum.top >= title.bottom, title.left, sum.left)

        // Check
        assertEquals(expected, actual)
    }
}
