package app.moneytracker.feature.operations.entry.logic

import app.moneytracker.core.designsystem.component.KeypadKey
import app.moneytracker.core.designsystem.format.groupThousands

internal sealed interface AmountResult {
    data object Empty : AmountResult
    data class Value(val minor: Long) : AmountResult
    data object NotPositive : AmountResult
    data object TooLarge : AmountResult
}

internal enum class AmountOperator(val symbol: Char) {
    Plus('+'),
    Minus('−'),
}

/**
 * Amount typed on the keypad: operands with `+` and `−` between them, evaluated left to right. Always
 * `operands.size == operators.size + 1`; the last operand is empty while an operator hangs at the end.
 */
internal data class AmountExpression(
    val operands: List<String> = listOf(""),
    val operators: List<AmountOperator> = emptyList(),
) {

    val display: String
        get() {
            if (operands.all { it.isEmpty() }) return "0"
            return buildString {
                operands.forEachIndexed { index, operand ->
                    if (index > 0) append(' ').append(operators[index - 1].symbol).append(' ')
                    append(formatOperand(operand))
                }
            }.trimEnd()
        }

    fun cleared(): AmountExpression = AmountExpression()

    /** The expression as it will be stored for a currency with [minorDigits] fraction digits. */
    fun truncated(minorDigits: Int): AmountExpression = copy(
        operands = operands.map { operand ->
            val comma = operand.indexOf(',')
            when {
                comma < 0 -> operand
                minorDigits <= 0 -> operand.substring(0, comma)
                else -> operand.substring(0, comma + 1) + operand.substring(comma + 1).take(minorDigits)
            }
        },
    )

    fun apply(key: KeypadKey, minorDigits: Int): AmountExpression = when (key) {
        is KeypadKey.Digit -> appendDigit(key.value, minorDigits)
        KeypadKey.TripleZero -> if (last == "" || last == "0") this else appendDigit(0, minorDigits)
            .appendDigit(0, minorDigits).appendDigit(0, minorDigits)
        KeypadKey.Comma -> appendComma(minorDigits)
        KeypadKey.Plus -> appendOperator(AmountOperator.Plus)
        KeypadKey.Minus -> appendOperator(AmountOperator.Minus)
        KeypadKey.Backspace -> backspace()
    }

    fun evaluate(minorDigits: Int): AmountResult {
        var total: Long? = null
        operands.forEachIndexed { index, operand ->
            if (operand.isEmpty()) return@forEachIndexed
            val minor = parseOperand(operand, minorDigits)
            val previous = total
            total = when {
                previous == null -> minor
                operators[index - 1] == AmountOperator.Plus -> addOrNull(previous, minor) ?: return AmountResult.TooLarge
                else -> addOrNull(previous, -minor) ?: return AmountResult.TooLarge
            }
        }
        val result = total ?: return AmountResult.Empty
        return if (result > 0) AmountResult.Value(result) else AmountResult.NotPositive
    }

    private val last: String get() = operands.last()

    private fun withLast(operand: String) = copy(operands = operands.dropLast(1) + operand)

    private fun appendDigit(digit: Int, minorDigits: Int): AmountExpression {
        val current = last
        val comma = current.indexOf(',')
        if (comma >= 0) {
            return if (current.length - comma - 1 < minorDigits) withLast(current + digit) else this
        }
        return when {
            current == "0" -> withLast(digit.toString())
            current.length >= MAX_INT_DIGITS -> this
            else -> withLast(current + digit)
        }
    }

    private fun appendComma(minorDigits: Int): AmountExpression = when {
        minorDigits <= 0 || last.contains(',') -> this
        last.isEmpty() -> withLast("0,")
        else -> withLast("$last,")
    }

    private fun appendOperator(operator: AmountOperator): AmountExpression = when {
        last.isEmpty() && operators.isEmpty() -> this
        last.isEmpty() -> copy(operators = operators.dropLast(1) + operator)
        else -> copy(operands = operands + "", operators = operators + operator)
    }

    private fun backspace(): AmountExpression = when {
        last.isNotEmpty() -> withLast(last.dropLast(1))
        operators.isNotEmpty() -> copy(operands = operands.dropLast(1), operators = operators.dropLast(1))
        else -> this
    }

    companion object {
        private const val MAX_INT_DIGITS = 12

        /** [padFraction]: a non-zero fraction keeps all [minorDigits] digits (`9 687,50`), a zero one is dropped. */
        fun ofMinor(amountMinor: Long, minorDigits: Int, padFraction: Boolean = false): AmountExpression {
            val padded = amountMinor.toString().padStart(minorDigits + 1, '0')
            val whole = padded.dropLast(minorDigits)
            val rawFraction = padded.takeLast(minorDigits)
            val fraction = if (padFraction) rawFraction.takeIf { it.any { digit -> digit != '0' } }.orEmpty() else rawFraction.trimEnd('0')
            return AmountExpression(listOf(if (fraction.isEmpty()) whole else "$whole,$fraction"))
        }

        private fun formatOperand(operand: String): String {
            val comma = operand.indexOf(',')
            if (comma < 0) return groupThousands(operand)
            return groupThousands(operand.substring(0, comma)) + operand.substring(comma)
        }

        private fun parseOperand(operand: String, minorDigits: Int): Long {
            val comma = operand.indexOf(',')
            val whole = if (comma < 0) operand else operand.substring(0, comma)
            val fraction = if (comma < 0) "" else operand.substring(comma + 1)
            val scaledFraction = fraction.take(minorDigits).padEnd(minorDigits, '0')
            return (whole + scaledFraction).toLong()
        }

        private fun addOrNull(a: Long, b: Long): Long? {
            val sum = a + b
            return if (((a xor sum) and (b xor sum)) < 0) null else sum
        }
    }
}
