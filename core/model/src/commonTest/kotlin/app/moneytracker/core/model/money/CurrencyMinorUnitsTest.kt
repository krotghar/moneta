package app.moneytracker.core.model.money

import kotlin.test.Test
import kotlin.test.assertEquals

class CurrencyMinorUnitsTest {

    @Test
    fun `WHEN default currency asked EXPECT two digits`() {
        // Prepare
        val expected = 2

        // Do
        val actual = CurrencyMinorUnits.of(CurrencyCode("AMD"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN yen asked EXPECT zero digits`() {
        // Prepare
        val expected = 0

        // Do
        val actual = CurrencyMinorUnits.of(CurrencyCode("JPY"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kuwaiti dinar asked EXPECT three digits`() {
        // Prepare
        val expected = 3

        // Do
        val actual = CurrencyMinorUnits.of(CurrencyCode("KWD"))

        // Check
        assertEquals(expected, actual)
    }
}
