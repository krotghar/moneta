package app.moneytracker.feature.accounts.editor

import androidx.compose.ui.text.AnnotatedString
import kotlin.test.Test
import kotlin.test.assertEquals

private const val SEPARATOR = "\u2006"

class GroupedAmountTransformationTest {

    @Test
    fun `WHEN amount with decimals typed EXPECT integer part grouped`() {
        // Prepare
        val expected = "2${SEPARATOR}000${SEPARATOR}000,00"

        // Do
        val actual = GroupedAmountTransformation.filter(AnnotatedString("2000000,00")).text.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN negative amount typed EXPECT sign kept before groups`() {
        // Prepare
        val expected = "-1${SEPARATOR}500"

        // Do
        val actual = GroupedAmountTransformation.filter(AnnotatedString("-1500")).text.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text is not a number EXPECT text unchanged`() {
        // Prepare
        val expected = "12a3456"

        // Do
        val actual = GroupedAmountTransformation.filter(AnnotatedString("12a3456")).text.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cursor is at the end of raw text EXPECT cursor at the end of grouped text`() {
        // Prepare
        val expected = "2${SEPARATOR}000${SEPARATOR}000,00".length

        // Do
        val actual = GroupedAmountTransformation.filter(AnnotatedString("2000000,00")).offsetMapping.originalToTransformed(10)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cursor is inside the second group EXPECT offset shifted by one separator`() {
        // Prepare
        val expected = 2 + SEPARATOR.length

        // Do
        val actual = GroupedAmountTransformation.filter(AnnotatedString("2000000,00")).offsetMapping.originalToTransformed(2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cursor is at the end of grouped text EXPECT cursor at the end of raw text`() {
        // Prepare
        val shownLength = "2${SEPARATOR}000${SEPARATOR}000,00".length
        val expected = 10

        // Do
        val actual = GroupedAmountTransformation.filter(AnnotatedString("2000000,00")).offsetMapping.transformedToOriginal(shownLength)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cursor is inside a separator EXPECT raw offset before it`() {
        // Prepare
        val expected = 1

        // Do
        val actual = GroupedAmountTransformation.filter(AnnotatedString("2000000,00")).offsetMapping.transformedToOriginal(2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount with decimal point typed EXPECT integer part grouped`() {
        // Prepare
        val expected = "2${SEPARATOR}000${SEPARATOR}000.50"

        // Do
        val actual = GroupedAmountTransformation.filter(AnnotatedString("2000000.50")).text.text

        // Check
        assertEquals(expected, actual)
    }
}
