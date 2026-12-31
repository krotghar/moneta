package app.moneta.feature.operations.entry.logic

import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.model.money.CurrencyCode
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

    @Test
    fun `WHEN digit typed at the caret EXPECT it inserted there and caret after it`() {
        // Prepare
        val start = AmountExpression(listOf("1200"))
        val expected = AmountEdit(AmountExpression(listOf("15200")), 2)

        // Do
        val actual = start.edit(five, 2, 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backspace pressed at the caret EXPECT the digit on the left removed`() {
        // Prepare
        val start = AmountExpression(listOf("1234"))
        val expected = AmountEdit(AmountExpression(listOf("134")), 1)

        // Do
        val actual = start.edit(backspace, 2, 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backspace pressed at the left edge EXPECT nothing changed`() {
        // Prepare
        val start = AmountExpression(listOf("12"))
        val expected = AmountEdit(AmountExpression(listOf("12")), 0)

        // Do
        val actual = start.edit(backspace, 2, 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN key pressed with the caret at the end EXPECT it behaving as without a caret`() {
        // Prepare
        val start = AmountExpression(listOf("0"))
        val expected = AmountEdit(AmountExpression(listOf("5")), null)

        // Do
        val actual = start.edit(five, 2, 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN thirteenth integer digit typed in the middle EXPECT it ignored`() {
        // Prepare
        val start = AmountExpression(listOf("999999999999"))
        val expected = AmountEdit(AmountExpression(listOf("999999999999")), 3)

        // Do
        val actual = start.edit(one, 2, 3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN extra fraction digit typed in the middle EXPECT it ignored`() {
        // Prepare
        val start = AmountExpression(listOf("1,25"))
        val expected = AmountEdit(AmountExpression(listOf("1,25")), 3)

        // Do
        val actual = start.edit(nine, 2, 3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN integer digit typed before a full fraction EXPECT it inserted`() {
        // Prepare
        val start = AmountExpression(listOf("1,25"))
        val expected = AmountEdit(AmountExpression(listOf("19,25")), 2)

        // Do
        val actual = start.edit(nine, 2, 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comma typed in the middle EXPECT fraction split at the caret`() {
        // Prepare
        val start = AmountExpression(listOf("1200"))
        val expected = AmountEdit(AmountExpression(listOf("12,00")), 3)

        // Do
        val actual = start.edit(comma, 2, 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comma typed where the fraction would be too long EXPECT it ignored`() {
        // Prepare
        val start = AmountExpression(listOf("1200"))
        val expected = AmountEdit(AmountExpression(listOf("1200")), 1)

        // Do
        val actual = start.edit(comma, 2, 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comma typed before the first digit EXPECT zero comma`() {
        // Prepare
        val start = AmountExpression(listOf("5"))
        val expected = AmountEdit(AmountExpression(listOf("0,5")), 2)

        // Do
        val actual = start.edit(comma, 2, 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero typed in the middle EXPECT two zeros inserted`() {
        // Prepare
        val start = AmountExpression(listOf("15"))
        val expected = AmountEdit(AmountExpression(listOf("1005")), 3)

        // Do
        val actual = start.edit(doubleZero, 2, 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operator typed inside a number EXPECT the number split`() {
        // Prepare
        val start = AmountExpression(listOf("1200"))
        val expected = AmountEdit(AmountExpression(listOf("12", "00"), listOf(AmountOperator.Plus)), 3)

        // Do
        val actual = start.edit(plus, 2, 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operator typed before an operator EXPECT it replaced`() {
        // Prepare
        val start = AmountExpression(listOf("5", "3"), listOf(AmountOperator.Plus))
        val expected = AmountEdit(AmountExpression(listOf("5", "3"), listOf(AmountOperator.Minus)), 2)

        // Do
        val actual = start.edit(minus, 2, 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operator typed after an operator EXPECT it replaced`() {
        // Prepare
        val start = AmountExpression(listOf("5", "3"), listOf(AmountOperator.Plus))
        val expected = AmountEdit(AmountExpression(listOf("5", "3"), listOf(AmountOperator.Minus)), 2)

        // Do
        val actual = start.edit(minus, 2, 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operator typed at the start EXPECT it ignored`() {
        // Prepare
        val start = AmountExpression(listOf("12"))
        val expected = AmountEdit(AmountExpression(listOf("12")), 0)

        // Do
        val actual = start.edit(plus, 2, 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operator between numbers erased EXPECT numbers glued`() {
        // Prepare
        val start = AmountExpression(listOf("12", "3"), listOf(AmountOperator.Plus))
        val expected = AmountEdit(AmountExpression(listOf("123")), 2)

        // Do
        val actual = start.edit(backspace, 2, 3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN glued numbers have two commas EXPECT first kept and fraction cut`() {
        // Prepare
        val start = AmountExpression(listOf("1,5", "2,25"), listOf(AmountOperator.Plus))
        val expected = AmountEdit(AmountExpression(listOf("1,52")), 3)

        // Do
        val actual = start.edit(backspace, 2, 4)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN glued numbers exceed twelve integer digits EXPECT backspace ignored`() {
        // Prepare
        val start = AmountExpression(listOf("9999999", "999999"), listOf(AmountOperator.Plus))
        val expected = AmountEdit(AmountExpression(listOf("9999999", "999999"), listOf(AmountOperator.Plus)), 8)

        // Do
        val actual = start.edit(backspace, 2, 8)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN erasing the comma would exceed twelve integer digits EXPECT it ignored`() {
        // Prepare
        val start = AmountExpression(listOf("999999999999,5"))
        val expected = AmountEdit(AmountExpression(listOf("999999999999,5")), 13)

        // Do
        val actual = start.edit(backspace, 2, 13)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN first digit of a round number erased EXPECT zeros kept`() {
        // Prepare
        val start = AmountExpression(listOf("100"))
        val expected = AmountEdit(AmountExpression(listOf("00")), 0)

        // Do
        val actual = start.edit(backspace, 2, 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN digit typed before kept zeros EXPECT round number again`() {
        // Prepare
        val start = AmountExpression(listOf("00"))
        val expected = AmountEdit(AmountExpression(listOf("200")), 1)

        // Do
        val actual = start.edit(two, 2, 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the number before an operator erased EXPECT the operator kept`() {
        // Prepare
        val start = AmountExpression(listOf("5", "3"), listOf(AmountOperator.Minus))
        val expected = AmountEdit(AmountExpression(listOf("", "3"), listOf(AmountOperator.Minus)), 0)

        // Do
        val actual = start.edit(backspace, 2, 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the only number left of a hanging operator erased EXPECT empty expression`() {
        // Prepare
        val start = AmountExpression(listOf("5", ""), listOf(AmountOperator.Plus))
        val expected = AmountEdit(AmountExpression(), null)

        // Do
        val actual = start.edit(backspace, 2, 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing stands before a minus EXPECT it subtracted from nothing`() {
        // Prepare
        val expression = AmountExpression(listOf("", "3"), listOf(AmountOperator.Minus))
        val expected = "$MINUS_SIGN 3" to AmountResult.NotPositive

        // Do
        val actual = expression.let { it.display to it.evaluate(2) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN caret stands next to a thousands separator EXPECT display position before it`() {
        // Prepare
        val expression = AmountExpression(listOf("1200"))
        val expected = 1

        // Do
        val actual = expression.displayPosition(1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tapped inside a thousands separator EXPECT caret after the digit on the left`() {
        // Prepare
        val expression = AmountExpression(listOf("1200"))
        val expected = listOf(1, 1)

        // Do
        val actual = listOf(2, 3).map(expression::rawPosition)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN caret stands around an operator EXPECT display position outside its spaces`() {
        // Prepare
        val expression = AmountExpression(listOf("5", "3"), listOf(AmountOperator.Plus))
        val expected = listOf(1, 4)

        // Do
        val actual = listOf(1, 2).map(expression::displayPosition)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tapped around an operator EXPECT caret before or after the operator`() {
        // Prepare
        val expression = AmountExpression(listOf("5", "3"), listOf(AmountOperator.Plus))
        val expected = listOf(1, 1, 2, 2, null)

        // Do
        val actual = listOf(1, 2, 3, 4, 5).map(expression::rawPosition)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tapped on the zero of an empty field EXPECT caret at the end`() {
        // Prepare
        val expected = null

        // Do
        val actual = AmountExpression().rawPosition(0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN field shows a sign before the amount EXPECT caret shifted by it`() {
        // Prepare
        val expression = AmountExpression(listOf("12"))
        val expected = 2 to AmountCaret(AmountSlot.From, expression, 1)

        // Do
        val actual = expression.fieldPosition("+12", 1) to expression.caretAt(AmountSlot.From, "+12", 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount changed by not the keypad EXPECT the caret left behind`() {
        // Prepare
        val caret = AmountCaret(AmountSlot.From, AmountExpression(listOf("12")), 1)
        val expected = listOf(1, null, null)

        // Do
        val actual = listOf(
            caret.positionIn(AmountSlot.From, AmountExpression(listOf("12"))),
            caret.positionIn(AmountSlot.From, AmountExpression(listOf("13"))),
            caret.positionIn(AmountSlot.To, AmountExpression(listOf("12"))),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backspace at the end leaves only signs EXPECT empty expression`() {
        // Prepare
        val starts = listOf(
            AmountExpression(listOf("", "3"), listOf(AmountOperator.Minus)),
            AmountExpression(listOf("", "", "3"), listOf(AmountOperator.Plus, AmountOperator.Minus)),
        )
        val expected = listOf(AmountExpression(), AmountExpression())

        // Do
        val actual = starts.map { it.apply(backspace, 2) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backspace at the end leaves a sign after a number EXPECT the sign kept`() {
        // Prepare
        val start = AmountExpression(listOf("5", "3"), listOf(AmountOperator.Minus))
        val expected = AmountExpression(listOf("5", ""), listOf(AmountOperator.Minus))

        // Do
        val actual = start.apply(backspace, 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN truncation leaves only signs EXPECT empty expression`() {
        // Prepare
        val start = AmountExpression(listOf("", ",5"), listOf(AmountOperator.Minus))
        val expected = AmountExpression()

        // Do
        val actual = start.truncated(0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount with any spaces and its sign is pasted EXPECT it read`() {
        // Prepare
        val texts = listOf("13 200,50 ֏", "13\u00A0200,50\u00A0֏", "13\u2006200,50\u2006\u2060֏")
        val expected = List(3) { "13200,50" }

        // Do
        val actual = texts.map { AmountExpression().pasted(it, 2, CurrencyCode("AMD"), caret = null)?.amount?.raw }

        // Check
        assertEquals<List<String?>>(expected, actual)
    }

    @Test
    fun `WHEN what is no amount is pasted EXPECT nothing`() {
        // Prepare
        val texts = listOf("", "обед", "12абв", "1,234", "11000\t12000", "-500", "13 200,50 $")
        val expected = List<String?>(texts.size) { null }

        // Do
        val actual = texts.map { AmountExpression().pasted(it, 2, CurrencyCode("AMD"), caret = null)?.amount?.raw }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pasted at the caret EXPECT it put in there with the caret after it`() {
        // Prepare
        val typed = AmountExpression(listOf("19"))
        val expected = "1509" to 3

        // Do
        val actual = typed.pasted("50", 2, CurrencyCode("AMD"), caret = 1).let { it?.amount?.raw to it?.caret }

        // Check
        assertEquals<Pair<String?, Int?>>(expected, actual)
    }
}
