package app.moneta.feature.operations.entry.logic

import app.moneta.core.designsystem.component.KeypadKey
import kotlin.test.Test
import kotlin.test.assertEquals

private val zero = KeypadKey.Digit(0)
private val one = KeypadKey.Digit(1)
private val two = KeypadKey.Digit(2)
private val three = KeypadKey.Digit(3)
private val five = KeypadKey.Digit(5)
private val nine = KeypadKey.Digit(9)
private val comma = KeypadKey.Comma
private val doubleZero = KeypadKey.DoubleZero
private val plus = KeypadKey.Plus
private val minus = KeypadKey.Minus
private val backspace = KeypadKey.Backspace

private const val THOUSANDS = "\u2006\u2060"
private const val MINUS_SIGN = "−"

class AmountExpressionTest {

    @Test
    fun `WHEN digits typed EXPECT thousands grouped in display`() {
        // Prepare
        val keys = listOf(one, two, doubleZero)
        val expected = "1${THOUSANDS}200"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }.display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing typed EXPECT zero in display and empty result`() {
        // Prepare
        val expected = "0" to AmountResult.Empty

        // Do
        val actual = AmountExpression().let { it.display to it.evaluate(2) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression with plus and minus evaluated EXPECT left to right sum in minor units`() {
        // Prepare
        val keys = listOf(one, two, zero, zero, plus, three, zero, zero, minus, five, zero)
        val expected = AmountResult.Value(145_000)

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }.evaluate(2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression displayed EXPECT operators with spaces around`() {
        // Prepare
        val keys = listOf(one, plus, two, minus, three)
        val expected = "1 + 2 $MINUS_SIGN 3"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }.display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comma typed on empty operand EXPECT zero comma`() {
        // Prepare
        val expected = "0,"

        // Do
        val actual = AmountExpression().apply(comma, 2).display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN second comma typed in operand EXPECT it ignored`() {
        // Prepare
        val keys = listOf(one, comma, five, comma)
        val expected = "1,5"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }.display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comma typed for currency without minor units EXPECT it ignored`() {
        // Prepare
        val keys = listOf(five, comma, five)
        val expected = AmountResult.Value(55)

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 0) }.evaluate(0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more fraction digits typed than currency has EXPECT extra digits ignored`() {
        // Prepare
        val keys = listOf(one, comma, two, three, five)
        val expected = AmountResult.Value(123)

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }.evaluate(2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN digit typed after leading zero EXPECT zero replaced`() {
        // Prepare
        val keys = listOf(zero, five)
        val expected = "5"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }.display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN zero typed twice EXPECT single zero`() {
        // Prepare
        val keys = listOf(zero, zero)
        val expected = "0"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }.display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero typed on empty operand EXPECT it ignored`() {
        // Prepare
        val expected = AmountExpression()

        // Do
        val actual = AmountExpression().apply(doubleZero, 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero typed on zero EXPECT it ignored`() {
        // Prepare
        val start = AmountExpression().apply(zero, 2)
        val expected = start

        // Do
        val actual = start.apply(doubleZero, 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero typed after digit EXPECT two zeros appended`() {
        // Prepare
        val expected = AmountResult.Value(50_000)

        // Do
        val actual = AmountExpression().apply(five, 2).apply(doubleZero, 2).evaluate(2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero typed after comma EXPECT two fraction zeros`() {
        // Prepare
        val keys = listOf(five, comma, doubleZero)
        val expected = "5,00"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }.display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero typed after one fraction digit EXPECT only one zero fits`() {
        // Prepare
        val keys = listOf(five, comma, one, doubleZero)
        val expected = "5,10"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }.display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more than twelve integer digits typed EXPECT extra digits ignored`() {
        // Prepare
        val keys = List(13) { nine }
        val expected = "999${THOUSANDS}999${THOUSANDS}999${THOUSANDS}999"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }.display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operator typed at start EXPECT it ignored`() {
        // Prepare
        val expected = AmountExpression()

        // Do
        val actual = AmountExpression().apply(minus, 2).apply(plus, 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two operators typed in a row EXPECT second replaces first`() {
        // Prepare
        val keys = listOf(five, plus, minus, two)
        val expected = AmountResult.Value(300)

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }.evaluate(2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operator hangs at the end EXPECT it ignored in result`() {
        // Prepare
        val keys = listOf(one, five, plus)
        val expected = AmountResult.Value(1_500)

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }.evaluate(2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backspace pressed on empty operand after operator EXPECT operator removed`() {
        // Prepare
        val keys = listOf(five, plus, backspace)
        val expected = AmountExpression(listOf("5"))

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backspace pressed on digit EXPECT last digit removed`() {
        // Prepare
        val keys = listOf(one, two, backspace)
        val expected = "1"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }.display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN result is not above zero EXPECT not positive`() {
        // Prepare
        val keys = listOf(one, minus, five)
        val expected = AmountResult.NotPositive

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }.evaluate(2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only zero typed EXPECT not positive`() {
        // Prepare
        val expected = AmountResult.NotPositive

        // Do
        val actual = AmountExpression().apply(zero, 2).evaluate(2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sum exceeds long EXPECT too large`() {
        // Prepare
        val expression = AmountExpression(
            operands = List(1_000) { "999999999999" },
            operators = List(999) { AmountOperator.Plus },
        )
        val expected = AmountResult.TooLarge

        // Do
        val actual = expression.evaluate(4)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount from minor units with kopecks EXPECT comma display`() {
        // Prepare
        val expected = "7,99"

        // Do
        val actual = AmountExpression.ofMinor(799, 2).display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount from whole minor units EXPECT no comma and grouped thousands`() {
        // Prepare
        val expected = "18${THOUSANDS}400"

        // Do
        val actual = AmountExpression.ofMinor(1_840_000, 2).display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount from minor units of currency without minor digits EXPECT grouped integer`() {
        // Prepare
        val expected = "5${THOUSANDS}000"

        // Do
        val actual = AmountExpression.ofMinor(5_000, 0).display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount from minor units with padded fraction EXPECT fraction kept to minor digits`() {
        // Prepare
        val expected = "9${THOUSANDS}687,50"

        // Do
        val actual = AmountExpression.ofMinor(968_750, 2, padFraction = true).display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount from whole minor units with padded fraction EXPECT no fraction`() {
        // Prepare
        val expected = "9${THOUSANDS}725"

        // Do
        val actual = AmountExpression.ofMinor(972_500, 2, padFraction = true).display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount from minor units evaluated EXPECT same minor units`() {
        // Prepare
        val expected = AmountResult.Value(1_240_15)

        // Do
        val actual = AmountExpression.ofMinor(1_240_15, 2).evaluate(2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression cleared EXPECT empty expression`() {
        // Prepare
        val expected = AmountExpression()

        // Do
        val actual = AmountExpression().apply(five, 2).apply(plus, 2).cleared()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression truncated to fewer minor digits EXPECT extra fraction dropped in every operand`() {
        // Prepare
        val keys = listOf(one, comma, two, three, plus, five, comma, nine)
        val start = keys.fold(AmountExpression()) { expression, key -> expression.apply(key, 2) }
        val expected = "1,2 + 5,9"

        // Do
        val actual = start.truncated(1).display

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression truncated to zero minor digits EXPECT integers only`() {
        // Prepare
        val start = AmountExpression.ofMinor(799, 2)
        val expected = "7"

        // Do
        val actual = start.truncated(0).display

        // Check
        assertEquals(expected, actual)
    }
}
