package app.moneytracker.feature.currency.calculator

import app.moneytracker.core.designsystem.component.CalcKey
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import com.ionspin.kotlin.bignum.integer.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val EUR = CurrencyCode("EUR")
private val JPY = CurrencyCode("JPY")
private val amdRate = FixedDecimal.parse("1")
private val usdRate = FixedDecimal.parse("387.5")
private val eurRate = FixedDecimal.parse("422")
private val hundred = Rational.of(100)

private fun long(value: Long) = BigInteger.fromLong(value)

private fun typed(vararg keys: CalcKey): CalcExpression = keys.fold(CalcExpression()) { expression, key -> expression.press(key) }

private val oneHundredTimesThree = typed(
    CalcKey.Digit(1), CalcKey.Digit(0), CalcKey.Digit(0), CalcKey.Times, CalcKey.Digit(3),
)

class CalcConversionTest {

    @Test
    fun `WHEN converting dollars to drams EXPECT amount times rate`() {
        // Prepare
        val expected = long(38_750)

        // Do
        val actual = convert(hundred, usdRate, amdRate, decimals = 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN converting dollars to euros EXPECT cross rate through drams`() {
        // Prepare
        val expected = long(9182)

        // Do
        val actual = convert(hundred, usdRate, eurRate, decimals = 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN result is exactly half a unit EXPECT rounding away from zero`() {
        // Prepare
        val half = Rational.of(long(1), long(2))
        val expected = long(1)

        // Do
        val actual = convert(half, amdRate, amdRate, decimals = 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is negative and half a unit EXPECT rounding away from zero`() {
        // Prepare
        val negativeHalf = Rational.of(long(-1), long(2))
        val expected = long(-1)

        // Do
        val actual = convert(negativeHalf, amdRate, amdRate, decimals = 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency is drams EXPECT no decimals`() {
        // Prepare
        val expected = 0

        // Do
        val actual = rowDecimals(AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency has no minor units EXPECT no decimals`() {
        // Prepare
        val expected = 0

        // Do
        val actual = rowDecimals(JPY)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency has cents EXPECT two decimals`() {
        // Prepare
        val expected = 2

        // Do
        val actual = rowDecimals(USD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN formatting drams EXPECT grouped thousands and the sign after no-break space`() {
        // Prepare
        val expected = "386\u2009\u2060250\u00A0֏"

        // Do
        val actual = formatRowAmount(long(386_250), 0, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN formatting negative euros EXPECT minus and two decimals`() {
        // Prepare
        val expected = "−91,82\u00A0€"

        // Do
        val actual = formatRowAmount(long(-9182), 2, EUR)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN formatting less than a unit EXPECT leading zero`() {
        // Prepare
        val expected = "0,05\u00A0$"

        // Do
        val actual = formatRowAmount(long(5), 2, USD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount exceeds Long EXPECT all digits`() {
        // Prepare
        val huge = BigInteger.parseString("123456789012345678901234", 10)
        val expected = "123\u2009\u2060456\u2009\u2060789\u2009\u2060012\u2009\u2060345\u2009\u2060678\u2009\u2060901\u2009\u2060234\u00A0֏"

        // Do
        val actual = formatRowAmount(huge, 0, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cross rate is at least one EXPECT two decimals`() {
        // Prepare
        val expected = "1\u00A0€ = 1,09\u00A0$"

        // Do
        val actual = crossRateText(EUR, eurRate, USD, usdRate)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cross rate is below one EXPECT four decimals`() {
        // Prepare
        val expected = "1\u00A0$ = 0,9182\u00A0€"

        // Do
        val actual = crossRateText(USD, usdRate, EUR, eurRate)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN drams are the source EXPECT small rate with four decimals`() {
        // Prepare
        val expected = "1\u00A0֏ = 0,0026\u00A0$"

        // Do
        val actual = crossRateText(AMD, amdRate, USD, usdRate)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing typed EXPECT zero in the field`() {
        // Prepare
        val expression = CalcExpression()
        val expected = "0"

        // Do
        val actual = fieldValueText(expression, expression.evaluate())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN number with fraction typed EXPECT grouped number as typed`() {
        // Prepare
        val expression = CalcExpression(listOf("1500,5"))
        val expected = "1\u2009\u2060500,5"

        // Do
        val actual = fieldValueText(expression, expression.evaluate())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comma is typed last EXPECT it stays in the field`() {
        // Prepare
        val expression = CalcExpression(listOf("0,"))
        val expected = "0,"

        // Do
        val actual = fieldValueText(expression, expression.evaluate())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression has whole result EXPECT no decimals`() {
        // Prepare
        val expected = "300"

        // Do
        val actual = fieldValueText(oneHundredTimesThree, oneHundredTimesThree.evaluate())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression has fractional result EXPECT two decimals`() {
        // Prepare
        val expression = oneHundredTimesThree.press(CalcKey.Divide).press(CalcKey.Digit(8))
        val expected = "37,50"

        // Do
        val actual = fieldValueText(expression, expression.evaluate())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dividing by zero EXPECT the note in the field`() {
        // Prepare
        val expression = typed(CalcKey.Digit(5), CalcKey.Divide, CalcKey.Digit(0))
        val expected = "на ноль не делится"

        // Do
        val actual = fieldValueText(expression, expression.evaluate())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression has an operator EXPECT it with equals sign`() {
        // Prepare
        val expected = "100 × 3 ="

        // Do
        val actual = expressionText(oneHundredTimesThree)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression has no operator EXPECT no text`() {
        // Prepare
        val expression = CalcExpression(listOf("100"))

        // Do
        val actual = expressionText(expression)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN expression is long EXPECT ellipsis and the tail`() {
        // Prepare
        val expression = CalcExpression(
            listOf("1000000", "2000000", "3000000", "4000000"),
            listOf(CalcOperator.Plus, CalcOperator.Times, CalcOperator.Minus),
        )
        val expected = "…3\u2009\u2060000\u2009\u2060000 − 4\u2009\u2060000\u2009\u2060000 ="

        // Do
        val actual = expressionText(expression)

        // Check
        assertEquals(expected, actual)
    }
}
