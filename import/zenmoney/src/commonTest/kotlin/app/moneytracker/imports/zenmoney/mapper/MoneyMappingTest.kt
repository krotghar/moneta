package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.imports.zenmoney.dto.ZenAmount
import kotlin.test.Test
import kotlin.test.assertEquals

private val RUB = CurrencyCode("RUB")
private val JPY = CurrencyCode("JPY")

private val intLiteral = ZenAmount("1500")
private val floatLiteral = ZenAmount("12.5")
private val twoDigitsLiteral = ZenAmount("0.07")
private val thirdDigitLiteral = ZenAmount("1.005")
private val thirdDigitZeroLiteral = ZenAmount("1.500")
private val negativeLiteral = ZenAmount("-3.20")
private val exponentLiteral = ZenAmount("1.0E7")
private val negativeExponentLiteral = ZenAmount("5e-1")
private val garbageLiteral = ZenAmount("abc")
private val wholeCurrencyLiteral = ZenAmount("100.4")

class MoneyMappingTest {

    @Test
    fun `WHEN literal is an integer EXPECT minor units without rounding`() {
        // Prepare
        val expected = ConvertedAmount(minor = 150000, rounded = false)

        // Do
        val actual = intLiteral.toMinorOrNull(RUB)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN literal is a float EXPECT minor units`() {
        // Prepare
        val expected = ConvertedAmount(minor = 1250, rounded = false)

        // Do
        val actual = floatLiteral.toMinorOrNull(RUB)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN literal has two fractional digits EXPECT exact minor units`() {
        // Prepare
        val expected = ConvertedAmount(minor = 7, rounded = false)

        // Do
        val actual = twoDigitsLiteral.toMinorOrNull(RUB)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN literal has a third fractional digit EXPECT rounded half away from zero and flagged`() {
        // Prepare
        val expected = ConvertedAmount(minor = 101, rounded = true)

        // Do
        val actual = thirdDigitLiteral.toMinorOrNull(RUB)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN extra fractional digits are zeros EXPECT not flagged as rounded`() {
        // Prepare
        val expected = ConvertedAmount(minor = 150, rounded = false)

        // Do
        val actual = thirdDigitZeroLiteral.toMinorOrNull(RUB)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN literal is negative EXPECT negative minor units`() {
        // Prepare
        val expected = ConvertedAmount(minor = -320, rounded = false)

        // Do
        val actual = negativeLiteral.toMinorOrNull(RUB)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN literal has an exponent EXPECT normalized minor units`() {
        // Prepare
        val expected = ConvertedAmount(minor = 1_000_000_000, rounded = false)

        // Do
        val actual = exponentLiteral.toMinorOrNull(RUB)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN literal has a negative exponent EXPECT normalized minor units`() {
        // Prepare
        val expected = ConvertedAmount(minor = 50, rounded = false)

        // Do
        val actual = negativeExponentLiteral.toMinorOrNull(RUB)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency has no minor units EXPECT fraction rounded and flagged`() {
        // Prepare
        val expected = ConvertedAmount(minor = 100, rounded = true)

        // Do
        val actual = wholeCurrencyLiteral.toMinorOrNull(JPY)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN literal is not a number EXPECT null`() {
        // Prepare
        val expected: ConvertedAmount? = null

        // Do
        val actual = garbageLiteral.toMinorOrNull(RUB)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is missing EXPECT zero`() {
        // Prepare
        val expected = ConvertedAmount(minor = 0, rounded = false)
        val missing: ZenAmount? = null

        // Do
        val actual = missing.toMinorOrNull(RUB)

        // Check
        assertEquals(expected, actual)
    }
}
