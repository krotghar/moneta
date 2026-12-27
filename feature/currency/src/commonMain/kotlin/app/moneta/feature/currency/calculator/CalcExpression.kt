package app.moneta.feature.currency.calculator

import app.moneta.core.designsystem.component.CalcKey
import com.ionspin.kotlin.bignum.integer.BigInteger

internal enum class CalcOperator(val symbol: Char) { Plus('+'), Minus('−'), Times('×'), Divide('÷') }

internal sealed interface CalcResult {
    data object Empty : CalcResult
    data class Value(val value: Rational) : CalcResult
    data object DivisionByZero : CalcResult
}

private const val MAX_INT_DIGITS = 12
private const val MAX_FRACTION_DIGITS = 2
private const val SIGN = '−'

// The app's formatted amounts carry it, so does pasted text.
private const val WORD_JOINER = '\u2060'

/**
 * Typed arithmetic expression: `operands.size == operators.size + 1`, the last operand is empty while an operator
 * hangs at the end. An operand is digits with at most one comma; the first one may start with `−` (the sign of
 * a negative result kept by `=`).
 */
internal data class CalcExpression(
    val operands: List<String> = listOf(""),
    val operators: List<CalcOperator> = emptyList(),
) {
    val hasOperator: Boolean get() = operators.isNotEmpty()

    companion object {
        /**
         * The expression typed as [text] key by key; `*`, `/`, `-`, `.` and spaces are understood. `null` when a
         * character is not one, or the keys would drop or replace it: the number would differ from the text.
         */
        fun parse(text: String): CalcExpression? {
            var expression = CalcExpression()
            var afterOperator = false
            for (char in text) {
                if (char.isWhitespace() || char == WORD_JOINER) continue
                val key = when (char) {
                    in '0'..'9' -> CalcKey.Digit(char - '0')
                    ',', '.' -> CalcKey.Comma
                    '+' -> CalcKey.Plus
                    '-', SIGN -> CalcKey.Minus
                    '*', '×' -> CalcKey.Times
                    '/', '÷' -> CalcKey.Divide
                    else -> return null
                }
                val isOperator = key == CalcKey.Plus || key == CalcKey.Minus || key == CalcKey.Times || key == CalcKey.Divide
                val leadsWithFactor = expression == CalcExpression() && (key == CalcKey.Times || key == CalcKey.Divide)
                if (isOperator && (afterOperator || leadsWithFactor)) return null
                val next = expression.press(key)
                val repeatedZero = key == CalcKey.Digit(0) && expression.operands.last() == "0"
                if (next == expression && !repeatedZero) return null
                expression = next
                afterOperator = isOperator
            }
            return expression
        }
    }

    fun press(key: CalcKey): CalcExpression = when (key) {
        is CalcKey.Digit -> appendDigits(key.value.toString())
        CalcKey.DoubleZero -> if (isBlankOrZero(operands.last())) this else appendDigits("00")
        CalcKey.Comma -> comma()
        CalcKey.Plus -> operator(CalcOperator.Plus)
        CalcKey.Minus -> operator(CalcOperator.Minus)
        CalcKey.Times -> operator(CalcOperator.Times)
        CalcKey.Divide -> operator(CalcOperator.Divide)
        CalcKey.Backspace -> backspace()
        CalcKey.Clear -> CalcExpression()
        CalcKey.Equals -> collapsed()
    }

    fun evaluate(): CalcResult {
        val values = operands.map { valueOf(it) }
        val count = if (values.last() == null) values.size - 1 else values.size
        if (count == 0) return CalcResult.Empty
        // × and ÷ first, left to right: the terms are what is left between + and −.
        val terms = mutableListOf(values[0]!!)
        val termOperators = mutableListOf<CalcOperator>()
        for (i in 1 until count) {
            val operand = values[i]!!
            when (val operator = operators[i - 1]) {
                CalcOperator.Times -> terms[terms.lastIndex] = terms.last() * operand
                CalcOperator.Divide -> {
                    if (operand.isZero) return CalcResult.DivisionByZero
                    terms[terms.lastIndex] = terms.last() / operand
                }
                CalcOperator.Plus, CalcOperator.Minus -> {
                    terms += operand
                    termOperators += operator
                }
            }
        }
        var sum = terms[0]
        termOperators.forEachIndexed { i, operator ->
            sum = if (operator == CalcOperator.Plus) sum + terms[i + 1] else sum - terms[i + 1]
        }
        return CalcResult.Value(sum)
    }

    /** `=`: the result, rounded to two decimals, becomes the only operand; division by zero clears. */
    private fun collapsed(): CalcExpression {
        val value = when (val result = evaluate()) {
            CalcResult.Empty, CalcResult.DivisionByZero -> return CalcExpression()
            is CalcResult.Value -> result.value
        }
        val scaled = value.roundTo(MAX_FRACTION_DIGITS)
        val digits = scaled.abs().toString().padStart(MAX_FRACTION_DIGITS + 1, '0')
        val fraction = digits.takeLast(MAX_FRACTION_DIGITS).trimEnd('0')
        val body = digits.dropLast(MAX_FRACTION_DIGITS) + if (fraction.isEmpty()) "" else ",$fraction"
        return CalcExpression(listOf(if (scaled.isNegative) "$SIGN$body" else body))
    }

    private fun withLast(operand: String) = copy(operands = operands.dropLast(1) + operand)

    private fun appendDigits(digits: String): CalcExpression {
        var operand = operands.last()
        for (digit in digits) {
            val unsigned = operand.removePrefix(SIGN.toString())
            val comma = unsigned.indexOf(',')
            operand = when {
                unsigned == "0" -> operand.dropLast(1) + digit
                comma < 0 && unsigned.length >= MAX_INT_DIGITS -> operand
                comma >= 0 && unsigned.length - comma - 1 >= MAX_FRACTION_DIGITS -> operand
                else -> operand + digit
            }
        }
        return withLast(operand)
    }

    private fun comma(): CalcExpression {
        val operand = operands.last()
        return when {
            ',' in operand -> this
            isBlank(operand) -> withLast("${operand.takeIf { it == SIGN.toString() } ?: ""}0,")
            else -> withLast("$operand,")
        }
    }

    private fun operator(operator: CalcOperator): CalcExpression {
        val operand = operands.last()
        return when {
            isBlank(operand) && operators.isEmpty() -> CalcExpression(listOf("0", ""), listOf(operator))
            isBlank(operand) -> copy(operators = operators.dropLast(1) + operator)
            else -> CalcExpression(
                operands.dropLast(1) + operand.removeSuffix(",") + "",
                operators + operator,
            )
        }
    }

    private fun backspace(): CalcExpression {
        val operand = operands.last()
        return when {
            operand.isNotEmpty() -> withLast(operand.dropLast(1))
            operators.isNotEmpty() -> CalcExpression(operands.dropLast(2) + operands[operands.size - 2], operators.dropLast(1))
            else -> this
        }
    }

    private fun isBlank(operand: String) = operand.isEmpty() || operand == SIGN.toString()
    private fun isBlankOrZero(operand: String) = isBlank(operand) || operand == "0"
}

/** Operand text → exact value; `null` for an empty operand, `5,` is 5. */
private fun valueOf(operand: String): Rational? {
    if (operand.isEmpty() || operand == SIGN.toString()) return null
    val negative = operand.startsWith(SIGN)
    val unsigned = operand.removePrefix(SIGN.toString())
    val comma = unsigned.indexOf(',')
    val digits = unsigned.replace(",", "")
    val scale = if (comma < 0) 0 else unsigned.length - comma - 1
    val num = BigInteger.parseString(digits.ifEmpty { "0" }, 10)
    val value = Rational.of(if (negative) -num else num, BigInteger.TEN.pow(scale))
    return value
}
