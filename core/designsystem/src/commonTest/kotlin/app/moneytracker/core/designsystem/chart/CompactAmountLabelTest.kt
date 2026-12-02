package app.moneytracker.core.designsystem.chart

import kotlin.test.Test
import kotlin.test.assertEquals

class CompactAmountLabelTest {
    @Test
    fun `WHEN zero EXPECT 0`() {
        // Prepare
        val expected = "0"

        // Do
        val actual = compactAmountLabel(0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN below a thousand EXPECT plain number`() {
        // Prepare
        val expected = "900"

        // Do
        val actual = compactAmountLabel(900)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN round thousands EXPECT к suffix`() {
        // Prepare
        val expected = "5к"

        // Do
        val actual = compactAmountLabel(5_000)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN thousands below ten with a fraction EXPECT one decimal with comma`() {
        // Prepare
        val expected = "1,5к"

        // Do
        val actual = compactAmountLabel(1_540)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN hundreds of thousands EXPECT whole thousands`() {
        // Prepare
        val expected = "250к"

        // Do
        val actual = compactAmountLabel(250_000)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tens of thousands with a remainder EXPECT rounded half away from zero`() {
        // Prepare
        val expected = "13к"

        // Do
        val actual = compactAmountLabel(12_500)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN thousands round up to a million EXPECT millions`() {
        // Prepare
        val expected = "1\u00A0млн"

        // Do
        val actual = compactAmountLabel(999_600)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN millions with a fraction EXPECT one decimal and no-break space`() {
        // Prepare
        val expected = "1,2\u00A0млн"

        // Do
        val actual = compactAmountLabel(1_240_000)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN round millions EXPECT no decimal`() {
        // Prepare
        val expected = "3\u00A0млн"

        // Do
        val actual = compactAmountLabel(3_000_000)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN negative thousands EXPECT minus sign U+2212`() {
        // Prepare
        val expected = "\u22125к"

        // Do
        val actual = compactAmountLabel(-5_000)

        // Check
        assertEquals(expected, actual)
    }
}
