package app.moneta.core.designsystem.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals

private val system = TextStyle(fontSize = 17.sp)

private fun TextRoles.weights() = listOf(title, nav, head, row, sub, amount, amountSecond, envelope, hero, body, label, chip, small).map { it.fontWeight }

class TextRolesTest {

    @Test
    fun `WHEN roles of the three layouts built EXPECT the same weights except the iPhone chip`() {
        // Prepare
        val phone = phoneTextRoles(FontFamily.SansSerif)
        // The chip of the iPhone is regular.
        val expected = listOf(phone.weights(), phone.copy(chip = phone.chip.copy(fontWeight = FontWeight.Normal)).weights())

        // Do
        val wide = wideTextRoles(FontFamily.SansSerif)
        val ios = iosTextRoles(system, system, system, system, system)
        val actual = listOf(wide.weights(), ios.weights())

        // Check
        assertEquals(expected, actual)
    }
}
