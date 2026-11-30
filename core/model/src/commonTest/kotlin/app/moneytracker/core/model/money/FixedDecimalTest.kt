package app.moneytracker.core.model.money

import kotlin.test.Test
import kotlin.test.assertEquals

class FixedDecimalTest {

    @Test
    fun `WHEN decimal string parsed EXPECT scaled value`() {
        // Prepare
        val expected = FixedDecimal(4_032_500_000_000)

        // Do
        val actual = FixedDecimal.parse("403.25")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN string with more than ten fraction digits parsed EXPECT rounded half away from zero`() {
        // Prepare
        val expected = FixedDecimal(12_345_678_902)

        // Do
        val actual = FixedDecimal.parse("1.23456789015")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN formatted EXPECT trailing zeros removed`() {
        // Prepare
        val expected = "403.25"

        // Do
        val actual = FixedDecimal(4_032_500_000_000).toPlainString()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN whole number formatted EXPECT no fraction`() {
        // Prepare
        val expected = "7"

        // Do
        val actual = FixedDecimal.parse("7.0").toPlainString()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN implied rate of transfer computed EXPECT rate per one unit`() {
        // Prepare
        val expected = FixedDecimal.parse("401.25")

        // Do
        val actual = FixedDecimal.ofRatio(4_012_500, 10_000)

        // Check
        assertEquals(expected, actual)
    }
}
