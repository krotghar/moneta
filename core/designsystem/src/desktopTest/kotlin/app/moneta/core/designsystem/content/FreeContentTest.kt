package app.moneta.core.designsystem.content

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

private val amounts = listOf(100L, 0L, -100L).map { Money(it, CurrencyCode("AMD")) }

@OptIn(InternalComposeUiApi::class)
class FreeContentTest {
    @get:Rule
    val swing = SwingThreadRule()

    private fun label(amount: Money): String {
        val scene = ImageComposeScene(width = 360, height = 200, density = Density(1f)) {
            MonetaTheme(darkTheme = false) { FreeContent(amount, stacked = false, onAmount = null) }
        }
        return scene.use {
            it.render()
            fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
            it.semanticsOwners.flatMap { owner -> walk(owner.unmergedRootSemanticsNode) }
                .firstNotNullOf { node -> node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text }
        }
    }

    @Test
    fun `WHEN free money is above zero, zero and below EXPECT the containers of the three states`() {
        // Prepare
        val actual = mutableListOf<Color>()
        val expected = mutableListOf<Color>()
        val scene = ImageComposeScene(width = 1, height = 1) {
            MonetaTheme(darkTheme = false) {
                actual.clear()
                expected.clear()
                amounts.forEach { actual += freeColors(it).first }
                expected += MonetaTheme.extendedColors.budgetOkContainer
                expected += MonetaTheme.colors.surfaceContainerLow
                expected += MonetaTheme.colors.errorContainer
            }
        }

        // Do
        scene.use { it.render() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money is above zero, zero and below EXPECT over-allocation said only below`() {
        // Prepare
        val expected = listOf("Свободно для распределения", "Свободно для распределения", "Распределено больше, чем есть")

        // Do
        val actual = amounts.map(::label)

        // Check
        assertEquals(expected, actual)
    }
}
