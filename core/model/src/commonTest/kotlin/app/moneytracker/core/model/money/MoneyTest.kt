package app.moneytracker.core.model.money

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val JPY = CurrencyCode("JPY")

private val amd1000 = Money(1000, AMD)
private val amd234 = Money(234, AMD)
private val usd500 = Money(500, USD)
private val amdMax = Money(Long.MAX_VALUE, AMD)
private val amd1 = Money(1, AMD)

class MoneyTest {

    @Test
    fun `WHEN same currency amounts added EXPECT sum`() {
        // Prepare
        val expected = Money(1234, AMD)

        // Do
        val actual = amd1000 + amd234

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN different currencies added EXPECT CurrencyMismatchException`() {
        // Prepare
        val expectedException = CurrencyMismatchException(AMD, USD)

        // Do
        val actual = assertFailsWith<CurrencyMismatchException> { amd1000 + usd500 }

        // Check
        assertEquals(expectedException.message, actual.message)
    }

    @Test
    fun `WHEN addition overflows EXPECT ArithmeticException`() {
        // Prepare / Do / Check
        assertFailsWith<ArithmeticException> { amdMax + amd1 }
    }

    @Test
    fun `WHEN decimal string with two digits parsed EXPECT minor units`() {
        // Prepare
        val expected = Money(1234, AMD)

        // Do
        val actual = Money.ofDecimal("12.34", AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN positive decimal string with extra digit parsed EXPECT rounded half away from zero`() {
        // Prepare
        val expected = Money(1, USD)

        // Do
        val actual = Money.ofDecimal("0.005", USD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN negative decimal string with extra digit parsed EXPECT rounded half away from zero`() {
        // Prepare
        val expected = Money(-1, USD)

        // Do
        val actual = Money.ofDecimal("-0.005", USD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN zero-digit currency parsed EXPECT no scaling`() {
        // Prepare
        val expected = Money(100, JPY)

        // Do
        val actual = Money.ofDecimal("100", JPY)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN negative amount formatted EXPECT leading minus and two digits`() {
        // Prepare
        val expected = "-0.05"

        // Do
        val actual = Money(-5, AMD).toDecimalString()

        // Check
        assertEquals(expected, actual)
    }
}
