package app.moneytracker.core.model.money

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val JPY = CurrencyCode("JPY")

class CurrencyConverterTest {

    @Test
    fun `WHEN currencies have same minor digits EXPECT amount multiplied by rate`() {
        // Prepare
        val amount = Money(1000, USD)
        val rate = FixedDecimal.parse("403.25")
        val expected = Money(403_250, AMD)

        // Do
        val actual = CurrencyConverter.convert(amount, rate, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN target has fewer minor digits EXPECT scaled down result`() {
        // Prepare
        val amount = Money(1000, USD)
        val rate = FixedDecimal.parse("150")
        val expected = Money(1500, JPY)

        // Do
        val actual = CurrencyConverter.convert(amount, rate, JPY)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN result is exactly half EXPECT rounded away from zero`() {
        // Prepare
        val amount = Money(1, USD)
        val rate = FixedDecimal.parse("0.5")
        val expected = Money(1, AMD)

        // Do
        val actual = CurrencyConverter.convert(amount, rate, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN negative result is exactly half EXPECT rounded away from zero`() {
        // Prepare
        val amount = Money(-1, USD)
        val rate = FixedDecimal.parse("0.5")
        val expected = Money(-1, AMD)

        // Do
        val actual = CurrencyConverter.convert(amount, rate, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN intermediate product exceeds Long but result fits EXPECT exact value`() {
        // Prepare
        val amount = Money(1_000_000_000_000_000, USD)
        val rate = FixedDecimal.parse("400.1234567891")
        val expected = Money(400_123_456_789_100_000, AMD)

        // Do
        val actual = CurrencyConverter.convert(amount, rate, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN result exceeds Long EXPECT ArithmeticException`() {
        // Prepare
        val amount = Money(100_000_000_000_000_000, USD)
        val rate = FixedDecimal.parse("400.1234567891")

        // Do / Check
        assertFailsWith<ArithmeticException> { CurrencyConverter.convert(amount, rate, AMD) }
    }
}
