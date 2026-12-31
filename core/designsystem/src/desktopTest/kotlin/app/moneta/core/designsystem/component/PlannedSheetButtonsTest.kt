package app.moneta.core.designsystem.component

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

class PlannedSheetButtonsTest {
    @get:Rule
    val swing = SwingThreadRule()

    @Test
    fun `WHEN buttons of a repeating and of a one-time rule shown EXPECT their words`() {
        // Prepare
        val expected = listOf(listOf(true, true, false), listOf(true, true, true))

        // Do
        val actual = listOf(false, true).map { oneTime ->
            TestScreen(width = 412, height = 200) { PlannedSheetButtons(oneTime, onPost = {}, onSkip = {}, onEdit = {}) }.use { screen ->
                listOf("Провести", "Пропустить", "Изменить").map(screen::has)
            }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN buttons of a repeating rule shown EXPECT both of the same height`() {
        // Prepare
        var post = Color.Unspecified
        var skip = Color.Unspecified
        val scene = ImageComposeScene(width = 412, height = 120, density = Density(1f)) {
            MonetaTheme(darkTheme = false) {
                post = MonetaTheme.extendedColors.planned
                skip = MonetaTheme.colors.outline
                PlannedSheetButtons(oneTime = false, onPost = {}, onSkip = {}, onEdit = {})
            }
        }
        val expected = 40 to 40

        // Do
        val pixels = scene.use { it.render().toComposeImageBitmap().toPixelMap() }
        fun heightOf(color: Color): Int {
            val rows = (0 until pixels.height).filter { y -> (0 until pixels.width).any { x -> pixels[x, y].toArgb() == color.toArgb() } }
            return rows.last() - rows.first() + 1
        }
        val actual = heightOf(post) to heightOf(skip)

        // Check
        assertEquals(expected, actual)
    }
}
