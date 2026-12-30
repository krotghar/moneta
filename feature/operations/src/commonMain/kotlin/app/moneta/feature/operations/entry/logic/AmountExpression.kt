package app.moneta.feature.operations.entry.logic

import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.groupThousands
import app.moneta.core.designsystem.format.ungroupAmount
import app.moneta.core.model.money.CurrencyCode

internal sealed interface AmountResult {
    data object Empty : AmountResult
    data class Value(val minor: Long) : AmountResult
    data object NotPositive : AmountResult
    data object TooLarge : AmountResult
}

internal enum class AmountOperator(val symbol: Char) {
    Plus('+'),
    Minus('−'),
    Times('×'),
    Divide('÷'),
}

/** What a key changed: [caret] is a position in the raw text of [amount], `null` — at the end. */
internal data class AmountEdit(val amount: AmountExpression, val caret: Int?)

/**
 * The caret of the keypad inside the amount of [slot], a position in the raw text of [amount]. It is kept apart from the
 * amount, so moving it changes nothing; an amount changed by anything but the keypad leaves it behind.
 */
internal data class AmountCaret(val slot: AmountSlot, val amount: AmountExpression, val position: Int)

internal fun AmountCaret?.positionIn(slot: AmountSlot, amount: AmountExpression): Int? =
    this?.takeIf { it.slot == slot && it.amount == amount }?.position

/**
 * Amount typed on the keypad: operands with operators between them, `×` and `÷` before `+` and `−`. Always
 * `operands.size == operators.size + 1`; the last operand is empty while an operator hangs at the end. Editing in the
 * middle may also empty another operand, which then counts as nothing.
 *
 * A caret is a position in the raw text — digits, commas and operators without spaces and thousands separators.
 */
internal data class AmountExpression(
    val operands: List<String> = listOf(""),
    val operators: List<AmountOperator> = emptyList(),
) {

    val display: String
        get() {
            if (operands.all { it.isEmpty() }) return "0"
            return buildList {
                operands.forEachIndexed { index, operand ->
                    if (index > 0) add(operators[index - 1].symbol.toString())
                    if (operand.isNotEmpty()) add(formatOperand(operand))
                }
            }.joinToString(" ")
        }

    /** As typed: [parse] reads it back. */
    val raw: String
        get() = buildString {
            operands.forEachIndexed { index, operand ->
                if (index > 0) append(operators[index - 1].symbol)
                append(operand)
            }
        }

    /** Where the caret at [position] of the raw text stands in [display]: never inside a thousands separator or « + ». */
    fun displayPosition(position: Int): Int {
        if (position <= 0) return 0
        val text = display
        var seen = 0
        text.forEachIndexed { index, char ->
            if (!isTyped(char)) return@forEachIndexed
            seen++
            if (seen == position) {
                return if (isOperator(char) && text.getOrNull(index + 1) == ' ') index + 2 else index + 1
            }
        }
        return text.length
    }

    /** The raw position of [position] of [display]; `null` — the end. */
    fun rawPosition(position: Int): Int? = display.take(position.coerceAtLeast(0)).count(::isTyped).takeIf { it < raw.length }

    /** The caret in a field that shows [value]: [display], maybe after a sign. */
    fun fieldPosition(value: String, caret: Int?): Int? = caret?.let { value.length - display.length + displayPosition(it) }

    /** The caret after a tap at [position] of the field [value]; `null` — the end. */
    fun caretAt(slot: AmountSlot, value: String, position: Int): AmountCaret? =
        rawPosition(position - (value.length - display.length))?.let { AmountCaret(slot, this, it) }

    /** [apply] at [caret]; a backspace removes the character before it. */
    fun edit(key: KeypadKey, minorDigits: Int, caret: Int?): AmountEdit {
        val text = raw
        if (caret == null || caret >= text.length) return AmountEdit(apply(key, minorDigits), null)
        return when (key) {
            is KeypadKey.Digit -> insertDigit(key.value, minorDigits, caret)
            KeypadKey.DoubleZero -> {
                if (operandAt(text, caret).isEmpty()) return AmountEdit(this, caret)
                val first = insertDigit(0, minorDigits, caret)
                first.amount.edit(KeypadKey.Digit(0), minorDigits, first.caret)
            }
            KeypadKey.Comma -> insertComma(minorDigits, caret)
            KeypadKey.Plus -> insertOperator(AmountOperator.Plus, caret)
            KeypadKey.Minus -> insertOperator(AmountOperator.Minus, caret)
            KeypadKey.Times -> insertOperator(AmountOperator.Times, caret)
            KeypadKey.Divide -> insertOperator(AmountOperator.Divide, caret)
            KeypadKey.Backspace -> backspaceAt(minorDigits, caret)
        }
    }

    private fun insertDigit(digit: Int, minorDigits: Int, at: Int): AmountEdit {
        val text = raw
        val operand = operandAt(text, at)
        val comma = operand.indexOf(',')
        val fits = if (comma >= 0 && at - operandStart(text, at) > comma) {
            operand.length - comma - 1 < minorDigits
        } else {
            (if (comma >= 0) comma else operand.length) < MAX_INT_DIGITS
        }
        return if (fits) edited(text.substring(0, at) + digit + text.substring(at), at + 1) else AmountEdit(this, at)
    }

    private fun insertComma(minorDigits: Int, at: Int): AmountEdit {
        val text = raw
        val operand = operandAt(text, at)
        val local = at - operandStart(text, at)
        if (minorDigits <= 0 || operand.contains(',') || operand.length - local > minorDigits) return AmountEdit(this, at)
        val typed = if (local == 0) "0," else ","
        return edited(text.substring(0, at) + typed + text.substring(at), at + typed.length)
    }

    private fun insertOperator(operator: AmountOperator, at: Int): AmountEdit {
        val text = raw
        return when {
            at == 0 -> AmountEdit(this, at)
            isOperator(text[at - 1]) -> edited(text.replaceRange(at - 1, at, operator.symbol.toString()), at)
            isOperator(text[at]) -> edited(text.replaceRange(at, at + 1, operator.symbol.toString()), at + 1)
            else -> edited(text.substring(0, at) + operator.symbol + text.substring(at), at + 1)
        }
    }

    /** Removing an operator glues the numbers, removing a comma glues the parts: the result is brought to the limits. */
    private fun backspaceAt(minorDigits: Int, at: Int): AmountEdit {
        if (at == 0) return AmountEdit(this, at)
        val text = raw.removeRange(at - 1, at)
        val position = at - 1
        val start = operandStart(text, position)
        val operand = operandAt(text, position)
        val comma = operand.indexOf(',')
        val whole = if (comma < 0) operand else operand.substring(0, comma)
        if (whole.length > MAX_INT_DIGITS) return AmountEdit(this, at)
        val kept = if (comma < 0) operand else "$whole," + operand.substring(comma + 1).filter { it != ',' }.take(minorDigits)
        return edited(text.replaceRange(start, start + operand.length, kept), position.coerceAtMost(start + kept.length))
    }

    private fun edited(text: String, caret: Int): AmountEdit {
        val operands = text.split(*OPERATOR_SYMBOLS)
        val operators = text.filter(::isOperator).map { symbol -> AmountOperator.entries.first { it.symbol == symbol } }
        val amount = AmountExpression(operands, operators).orEmptyIfNoNumbers()
        return AmountEdit(amount, caret.takeIf { it < text.length && amount != AmountExpression() })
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
    ).orEmptyIfNoNumbers()

    fun apply(key: KeypadKey, minorDigits: Int): AmountExpression = when (key) {
        is KeypadKey.Digit -> appendDigit(key.value, minorDigits)
        KeypadKey.DoubleZero -> if (last == "" || last == "0") this else appendDigit(0, minorDigits).appendDigit(0, minorDigits)
        KeypadKey.Comma -> appendComma(minorDigits)
        KeypadKey.Plus -> appendOperator(AmountOperator.Plus)
        KeypadKey.Minus -> appendOperator(AmountOperator.Minus)
        KeypadKey.Times -> appendOperator(AmountOperator.Times)
        KeypadKey.Divide -> appendOperator(AmountOperator.Divide)
        KeypadKey.Backspace -> backspace().orEmptyIfNoNumbers()
    }

    /** Exact until the end; the result is rounded to the minor unit, a half goes up. */
    fun evaluate(minorDigits: Int): AmountResult {
        var one = 1L
        repeat(minorDigits) { one *= 10 }
        var sum: Fraction? = null
        var term: Fraction? = null
        operands.forEachIndexed { index, operand ->
            if (operand.isEmpty()) return@forEachIndexed
            val minor = parseOperand(operand, minorDigits)
            val operator = operators.getOrNull(index - 1)
            val last = term
            if (last != null && operator == AmountOperator.Times) {
                term = last.times(minor, one) ?: return AmountResult.TooLarge
            } else if (last != null && operator == AmountOperator.Divide) {
                if (minor == 0L) return AmountResult.NotPositive
                term = last.times(one, minor) ?: return AmountResult.TooLarge
            } else {
                if (last != null) sum = sum.plus(last) ?: return AmountResult.TooLarge
                term = Fraction(if (operator == AmountOperator.Minus) -minor else minor, 1)
            }
        }
        val last = term ?: return AmountResult.Empty
        val result = (sum.plus(last) ?: return AmountResult.TooLarge).rounded()
        return if (result > 0) AmountResult.Value(result) else AmountResult.NotPositive
    }

    /** Signs without a single number would be invisible: the display shows «0» then. */
    private fun orEmptyIfNoNumbers(): AmountExpression = if (operands.all { it.isEmpty() }) AmountExpression() else this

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
        private val OPERATOR_SYMBOLS = AmountOperator.entries.map { it.symbol }.toCharArray()

        private fun isOperator(char: Char): Boolean = char in OPERATOR_SYMBOLS

        /** A character of the raw text, as opposed to the spaces and separators [display] adds. */
        private fun isTyped(char: Char): Boolean = char.isDigit() || char == ',' || isOperator(char)

        private fun operandStart(text: String, at: Int): Int = text.substring(0, at).indexOfLast(::isOperator) + 1

        private fun operandAt(text: String, at: Int): String {
            val start = operandStart(text, at)
            val end = text.indexOfAny(OPERATOR_SYMBOLS, start).takeIf { it >= 0 } ?: text.length
            return text.substring(start, end)
        }

        /**
         * An amount typed or pasted as text: numbers with `+` and `−` between them. `null` when it cannot be read as it is:
         * nothing is dropped or guessed, so «1,234» is not 1,23. Only the sign of the account's own [currency] may follow.
         * Blank text is an empty expression.
         */
        fun parse(text: String, minorDigits: Int, currency: CurrencyCode): AmountExpression? {
            val compact = (ungroupAmount(text) ?: return null)
                .removeSuffix(currencySymbol(currency))
                .map { MEANT[it] ?: it }
                .joinToString("")
            if (compact.isEmpty()) return if (text.isBlank()) AmountExpression() else null
            if (!compact.all(::isParsed)) return null
            val operands = compact.split(*OPERATOR_SYMBOLS)
            if (operands.any { !isWholeNumber(it, minorDigits) }) return null
            val operators = compact.filter(::isOperator).map { symbol -> AmountOperator.entries.first { it.symbol == symbol } }
            return AmountExpression(operands, operators)
        }

        private val MEANT = mapOf('.' to ',', '-' to AmountOperator.Minus.symbol, '–' to AmountOperator.Minus.symbol)

        private fun isParsed(char: Char): Boolean = char in '0'..'9' || char == ',' || char == AmountOperator.Plus.symbol || char == AmountOperator.Minus.symbol

        private fun isWholeNumber(operand: String, minorDigits: Int): Boolean {
            val parts = operand.split(',')
            val fraction = parts.getOrNull(1)
            return parts.size <= 2 && parts[0].length in 1..MAX_INT_DIGITS && (fraction == null || fraction.length in 1..minorDigits)
        }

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
            return (whole + scaledFraction).ifEmpty { "0" }.toLong()
        }
    }
}

/** Of minor units, with the numerator and the denominator in a `Long`; `null` from its functions — they do not fit. */
private class Fraction(val top: Long, val bottom: Long) {
    fun times(by: Long, over: Long): Fraction? {
        val first = gcd(top, over)
        val second = gcd(by, bottom)
        return Fraction(
            productOrNull(top / first, by / second) ?: return null,
            productOrNull(bottom / second, over / first) ?: return null,
        )
    }

    fun rounded(): Long {
        val whole = top / bottom
        val rest = top % bottom
        return if (rest >= bottom - rest) whole + 1 else whole
    }
}

private fun Fraction?.plus(other: Fraction): Fraction? {
    if (this == null) return other
    val common = gcd(bottom, other.bottom)
    val left = productOrNull(top, other.bottom / common) ?: return null
    val right = productOrNull(other.top, bottom / common) ?: return null
    return Fraction(sumOrNull(left, right) ?: return null, productOrNull(bottom, other.bottom / common) ?: return null)
}

private fun gcd(a: Long, b: Long): Long {
    var first = if (a < 0) -a else a
    var second = if (b < 0) -b else b
    while (second != 0L) {
        val rest = first % second
        first = second
        second = rest
    }
    return if (first == 0L) 1 else first
}

private fun sumOrNull(a: Long, b: Long): Long? {
    val sum = a + b
    return if (((a xor sum) and (b xor sum)) < 0) null else sum
}

private fun productOrNull(a: Long, b: Long): Long? {
    val product = a * b
    return if (a != 0L && product / a != b) null else product
}
