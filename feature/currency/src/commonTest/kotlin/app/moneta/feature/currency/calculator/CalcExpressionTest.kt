package app.moneta.feature.currency.calculator

import app.moneta.core.designsystem.component.CalcKey
import com.ionspin.kotlin.bignum.integer.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals

private val keyChars = mapOf(
    '+' to CalcKey.Plus, '−' to CalcKey.Minus, '×' to CalcKey.Times, '÷' to CalcKey.Divide,
    ',' to CalcKey.Comma, 'D' to CalcKey.DoubleZero, '<' to CalcKey.Backspace, 'C' to CalcKey.Clear, '=' to CalcKey.Equals,
)

/** Presses the keys written as a string: digits, `+ − × ÷ ,`, `D` = 00, `<` = backspace, `C`, `=`. */
private fun type(keys: String): CalcExpression =
    keys.fold(CalcExpression()) { expression, char ->
        expression.press(keyChars[char] ?: CalcKey.Digit(char.digitToInt()))
    }

private fun valueOf(keys: String, decimals: Int = 2): BigInteger =
    (type(keys).evaluate() as CalcResult.Value).value.roundTo(decimals)

private fun scaled(value: Long) = BigInteger.fromLong(value)

class CalcExpressionTest {

    @Test
    fun `WHEN plus then times EXPECT multiplication first`() {
        // Prepare
        val expected = scaled(1400)

        // Do
        val actual = valueOf("2+3×4")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN times then divide EXPECT left to right`() {
        // Prepare
        val expected = scaled(15000)

        // Do
        val actual = valueOf("100×3÷2")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN minus then divide EXPECT division first`() {
        // Prepare
        val expected = scaled(800)

        // Do
        val actual = valueOf("10−4÷2")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operator pressed twice EXPECT the second replaces the first`() {
        // Prepare
        val expected = CalcExpression(listOf("5", ""), listOf(CalcOperator.Times))

        // Do
        val actual = type("5+×")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operator pressed on empty expression EXPECT zero with the operator`() {
        // Prepare
        val expected = CalcExpression(listOf("0", ""), listOf(CalcOperator.Plus))

        // Do
        val actual = type("+")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comma pressed twice in a number EXPECT the second ignored`() {
        // Prepare
        val expected = CalcExpression(listOf("1,5"))

        // Do
        val actual = type("1,,5")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comma pressed on empty operand EXPECT zero comma`() {
        // Prepare
        val expected = CalcExpression(listOf("0,"))

        // Do
        val actual = type(",")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN third decimal typed EXPECT it ignored`() {
        // Prepare
        val expected = CalcExpression(listOf("1,23"))

        // Do
        val actual = type("1,234")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN thirteenth integer digit typed EXPECT it ignored`() {
        // Prepare
        val expected = CalcExpression(listOf("123456789012"))

        // Do
        val actual = type("1234567890123")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero pressed on empty operand EXPECT nothing typed`() {
        // Prepare
        val expected = CalcExpression()

        // Do
        val actual = type("D")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero pressed on zero EXPECT zero stays`() {
        // Prepare
        val expected = CalcExpression(listOf("0"))

        // Do
        val actual = type("0D")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero pressed after five EXPECT five hundred`() {
        // Prepare
        val expected = CalcExpression(listOf("500"))

        // Do
        val actual = type("5D")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero pressed after one fraction digit EXPECT only one zero fits`() {
        // Prepare
        val expected = CalcExpression(listOf("5,10"))

        // Do
        val actual = type("5,1D")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN trailing operator hangs EXPECT it does not change the result`() {
        // Prepare
        val expected = scaled(500)

        // Do
        val actual = valueOf("5+")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dividing by zero EXPECT division by zero result`() {
        // Prepare
        val expected = CalcResult.DivisionByZero

        // Do
        val actual = type("5÷0").evaluate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing typed EXPECT empty result`() {
        // Prepare
        val expected = CalcResult.Empty

        // Do
        val actual = CalcExpression().evaluate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN equals pressed after division EXPECT result rounded to two decimals`() {
        // Prepare
        val expected = CalcExpression(listOf("33,33"))

        // Do
        val actual = type("100÷3=")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN digit typed after equals EXPECT it appended to the result`() {
        // Prepare
        val expected = CalcExpression(listOf("67"))

        // Do
        val actual = type("2×3=7")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN equals pressed on division by zero EXPECT empty expression`() {
        // Prepare
        val expected = CalcExpression()

        // Do
        val actual = type("5÷0=")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN result is negative after equals EXPECT sign kept and next operation counts from it`() {
        // Prepare
        val expected = scaled(-200)

        // Do
        val actual = valueOf("2−5=+1")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN equals pressed with negative result EXPECT minus in the operand`() {
        // Prepare
        val expected = CalcExpression(listOf("−3"))

        // Do
        val actual = type("2−5=")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN clear pressed EXPECT empty expression`() {
        // Prepare
        val expected = CalcExpression()

        // Do
        val actual = type("12+3C")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backspace pressed EXPECT last character erased`() {
        // Prepare
        val expected = CalcExpression(listOf("12"))

        // Do
        val actual = type("123<")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backspace pressed after operator EXPECT operator removed with its empty operand`() {
        // Prepare
        val expected = CalcExpression(listOf("12"))

        // Do
        val actual = type("12+<")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backspace pressed on a negative single digit EXPECT sign erased last`() {
        // Prepare
        val expected = CalcExpression(listOf("−"), emptyList())

        // Do
        val actual = type("2−5=<")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN decimals added EXPECT exact sum without floating point error`() {
        // Prepare
        val expected = scaled(3)

        // Do
        val actual = valueOf("0,1+0,2", decimals = 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one third multiplied by three EXPECT exactly one`() {
        // Prepare
        val expected = scaled(100)

        // Do
        val actual = valueOf("1÷3×3")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text with keyboard operators and spaces parsed EXPECT the same as pressed keys`() {
        // Prepare
        val expected = type("45×3+12−8÷2")

        // Do
        val actual = CalcExpression.parse(" 45 * 3 + 12 - 8 / 2 ")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text with a dot and typographic spaces parsed EXPECT digits joined and a comma`() {
        // Prepare
        val expected = CalcExpression(listOf("1234,5"))

        // Do
        val actual = CalcExpression.parse("1\u00A0\u2060234.5")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text starts with a minus EXPECT it counts from zero`() {
        // Prepare
        val expected = CalcExpression(listOf("0", "5"), listOf(CalcOperator.Minus))

        // Do
        val actual = CalcExpression.parse("-5")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text ends with an operator EXPECT it left hanging`() {
        // Prepare
        val expected = CalcExpression(listOf("45", ""), listOf(CalcOperator.Times))

        // Do
        val actual = CalcExpression.parse("45*")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text has leading zeros EXPECT the number without them`() {
        // Prepare
        val expected = CalcExpression(listOf("7"))

        // Do
        val actual = CalcExpression.parse("007")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN empty text parsed EXPECT empty expression`() {
        // Prepare
        val expected = CalcExpression()

        // Do
        val actual = CalcExpression.parse("")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text has a letter EXPECT not parsed`() {
        // Prepare
        val expected: CalcExpression? = null

        // Do
        val actual = CalcExpression.parse("12a")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text has a third decimal EXPECT not parsed`() {
        // Prepare
        val expected: CalcExpression? = null

        // Do
        val actual = CalcExpression.parse("1,234")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text has a second comma EXPECT not parsed`() {
        // Prepare
        val expected: CalcExpression? = null

        // Do
        val actual = CalcExpression.parse("1,2,3")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text has two operators in a row EXPECT not parsed`() {
        // Prepare
        val expected: CalcExpression? = null

        // Do
        val actual = CalcExpression.parse("5*-3")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text has a repeated operator EXPECT not parsed`() {
        // Prepare
        val expected: CalcExpression? = null

        // Do
        val actual = CalcExpression.parse("5++3")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text has a leading multiplication EXPECT not parsed`() {
        // Prepare
        val expected: CalcExpression? = null

        // Do
        val actual = CalcExpression.parse("*5")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text has a thirteenth integer digit EXPECT not parsed`() {
        // Prepare
        val expected: CalcExpression? = null

        // Do
        val actual = CalcExpression.parse("1234567890123")

        // Check
        assertEquals(expected, actual)
    }
}
