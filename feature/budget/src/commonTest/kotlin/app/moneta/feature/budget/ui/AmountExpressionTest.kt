package app.moneta.feature.budget.ui

import app.moneta.core.designsystem.component.KeypadKey
import kotlin.test.Test
import kotlin.test.assertEquals

private val six = KeypadKey.Digit(6)
private val three = KeypadKey.Digit(3)
private val five = KeypadKey.Digit(5)
private val zeroKey = KeypadKey.Digit(0)

class AmountExpressionTest {

    @Test
    fun `WHEN digits and double zero typed EXPECT amount in minor units`() {
        // Prepare
        val keys = listOf(six, three, KeypadKey.DoubleZero)
        val expected = 630_000L

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.press(key) }.valueMinor()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sum and difference typed EXPECT they are added up`() {
        // Prepare
        val keys = listOf(six, KeypadKey.DoubleZero, KeypadKey.Plus, five, zeroKey, zeroKey, KeypadKey.Minus, three, zeroKey, zeroKey)
        val expected = 80_000L

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.press(key) }.valueMinor()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comma and two decimals typed EXPECT minor units of the fraction`() {
        // Prepare
        val keys = listOf(five, KeypadKey.Comma, five, five, five)
        val expected = 555L

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.press(key) }.valueMinor()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression ends with an operator EXPECT no value yet`() {
        // Prepare
        val keys = listOf(five, KeypadKey.Plus)
        val expected: Long? = null

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.press(key) }.valueMinor()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two operators typed in a row EXPECT the last one replaces the first`() {
        // Prepare
        val keys = listOf(five, KeypadKey.Plus, KeypadKey.Minus, three)
        val expected = "5 − 3"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.press(key) }.display()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN large amount displayed EXPECT no-break thousands separators`() {
        // Prepare
        val expression = AmountExpression("1234567,5")
        val expected = "1 ⁠234 ⁠567,5"

        // Do
        val actual = expression.display()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount with kopecks set from a chip EXPECT it is typed back without trailing zeros`() {
        // Prepare
        val expected = AmountExpression("137,2")

        // Do
        val actual = AmountExpression.of(13_720, 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more than twelve integer digits typed EXPECT the extra ones ignored`() {
        // Prepare
        val keys = List(13) { KeypadKey.Digit(9) }
        val expected = "999999999999"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.press(key) }.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero typed after comma EXPECT two fraction zeros`() {
        // Prepare
        val keys = listOf(five, KeypadKey.Comma, KeypadKey.DoubleZero)
        val expected = "5,00"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.press(key) }.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero does not fit the fraction EXPECT it ignored`() {
        // Prepare
        val keys = listOf(five, KeypadKey.Comma, three, KeypadKey.DoubleZero)
        val expected = "5,3"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.press(key) }.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero typed on empty text EXPECT it ignored`() {
        // Prepare
        val expected = ""

        // Do
        val actual = AmountExpression().press(KeypadKey.DoubleZero).text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero typed on zero EXPECT it ignored`() {
        // Prepare
        val start = AmountExpression("0")
        val expected = "0"

        // Do
        val actual = start.press(KeypadKey.DoubleZero).text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency has no minor units EXPECT comma ignored`() {
        // Prepare
        val keys = listOf(five, KeypadKey.Comma, three)
        val expected = 53L

        // Do
        val actual = keys.fold(AmountExpression(minorDigits = 0)) { expression, key -> expression.press(key) }.valueMinor()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount set from a chip in a currency without minor units EXPECT whole number`() {
        // Prepare
        val expected = AmountExpression("1372", 0)

        // Do
        val actual = AmountExpression.of(1_372, 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN digit typed after a single zero EXPECT the zero replaced`() {
        // Prepare
        val keys = listOf(zeroKey, five)
        val expected = "5"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.press(key) }.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comma typed first EXPECT leading zero added`() {
        // Prepare
        val keys = listOf(KeypadKey.Comma, five)
        val expected = "0,5"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.press(key) }.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backspace pressed EXPECT the last character removed`() {
        // Prepare
        val keys = listOf(six, KeypadKey.Plus, KeypadKey.Backspace, three)
        val expected = "63"

        // Do
        val actual = keys.fold(AmountExpression()) { expression, key -> expression.press(key) }.text

        // Check
        assertEquals(expected, actual)
    }
}
