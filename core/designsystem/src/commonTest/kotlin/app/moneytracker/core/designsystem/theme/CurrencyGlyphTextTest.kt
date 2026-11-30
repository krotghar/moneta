package app.moneytracker.core.designsystem.theme

import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import kotlin.test.Test
import kotlin.test.assertEquals

private val armenian = FontFamily.Cursive
private const val AMOUNT_WITH_DRAM = "−18 400 ֏"
private const val AMOUNT_WITHOUT_DRAM = "500,00 $"

class CurrencyGlyphTextTest {

    @Test
    fun `WHEN text has dram sign EXPECT only the sign set in the Armenian family`() {
        // Prepare
        val expected = buildAnnotatedString {
            append("−18 400 ")
            withStyle(SpanStyle(fontFamily = armenian, letterSpacing = 0.em)) { append("֏") }
        }

        // Do
        val actual = currencyGlyphText(AMOUNT_WITH_DRAM, armenian)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text has no dram sign EXPECT plain text without spans`() {
        // Prepare
        val expected = buildAnnotatedString { append(AMOUNT_WITHOUT_DRAM) }

        // Do
        val actual = currencyGlyphText(AMOUNT_WITHOUT_DRAM, armenian)

        // Check
        assertEquals(expected, actual)
    }
}
