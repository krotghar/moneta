package app.moneta.feature.budget.ui

import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.format.groupThousands

/**
 * What the keypad typed: numbers joined with `+` and `−`, comma as the decimal separator («6300+1500,5»).
 * [minorDigits] — minor units of the currency; no comma when it has none.
 */
internal data class AmountExpression(val text: String = "", val minorDigits: Int = 2) {

    fun press(key: KeypadKey): AmountExpression = when (key) {
        is KeypadKey.Digit -> append(key.value.toString())
        KeypadKey.DoubleZero -> if (operand.isEmpty() || operand == "0") this else append("00")
        KeypadKey.Comma -> when {
            minorDigits == 0 || ',' in operand -> this
            operand.isEmpty() -> copy(text = text + "0,")
            else -> copy(text = text + ",")
        }
        KeypadKey.Plus -> operator('+')
        KeypadKey.Minus -> operator('-')
        KeypadKey.Times, KeypadKey.Divide -> this
        KeypadKey.Backspace -> copy(text = text.dropLast(1))
    }

    fun clear(): AmountExpression = copy(text = "")

    /** Value in minor units; null while there is nothing to add up yet. */
    fun valueMinor(): Long? {
        if (text.isEmpty()) return null
        var total = 0L
        var sign = 1L
        var number = StringBuilder()
        fun flush(): Boolean {
            if (number.isEmpty()) return false
            val parsed = parseOperand(number.toString()) ?: return false
            total += sign * parsed
            number = StringBuilder()
            return true
        }
        for (char in text) {
            when (char) {
                '+', '-' -> {
                    if (!flush()) return null
                    sign = if (char == '+') 1L else -1L
                }
                else -> number.append(char)
            }
        }
        return if (flush()) total else null
    }

    /** «6 300 + 1 500,5» with no-break thousands separators and the true minus sign. */
    fun display(): String {
        if (text.isEmpty()) return "0"
        val out = StringBuilder()
        var number = StringBuilder()
        fun flush() {
            if (number.isEmpty()) return
            val raw = number.toString()
            val intPart = raw.substringBefore(',')
            out.append(if (intPart.isEmpty()) "" else groupThousands(intPart))
            if (',' in raw) out.append(',').append(raw.substringAfter(','))
            number = StringBuilder()
        }
        for (char in text) {
            when (char) {
                '+' -> { flush(); out.append(" + ") }
                '-' -> { flush(); out.append(" − ") }
                else -> number.append(char)
            }
        }
        flush()
        return out.toString()
    }

    private val operand: String get() = text.takeLastWhile { it != '+' && it != '-' }

    private fun append(digits: String): AmountExpression {
        val current = operand
        if (',' in current && current.substringAfter(',').length + digits.length > minorDigits) return this
        val whole = current.substringBefore(',')
        if (',' !in current && whole.length + digits.length > MAX_INTEGER_DIGITS) return this
        return if (current == "0") copy(text = text.dropLast(1) + digits) else copy(text = text + digits)
    }

    private fun operator(op: Char): AmountExpression = when {
        text.isEmpty() -> this
        text.last() == '+' || text.last() == '-' -> copy(text = text.dropLast(1) + op)
        else -> copy(text = text + op)
    }

    private fun parseOperand(raw: String): Long? {
        val whole = raw.substringBefore(',').ifEmpty { "0" }
        val fraction = if (',' in raw) raw.substringAfter(',') else ""
        if (fraction.length > minorDigits) return null
        val wholeValue = whole.toLongOrNull() ?: return null
        val fractionValue = fraction.padEnd(minorDigits, '0').ifEmpty { "0" }.toLong()
        var scale = 1L
        repeat(minorDigits) { scale *= 10 }
        return wholeValue * scale + fractionValue
    }

    companion object {
        private const val MAX_INTEGER_DIGITS = 12

        /** Expression holding one positive amount, e.g. from a quick-amount chip. */
        fun of(amountMinor: Long, minorDigits: Int): AmountExpression {
            var scale = 1L
            repeat(minorDigits) { scale *= 10 }
            val whole = amountMinor / scale
            val fraction = amountMinor % scale
            val text = if (fraction == 0L) {
                whole.toString()
            } else {
                whole.toString() + "," + fraction.toString().padStart(minorDigits, '0').trimEnd('0')
            }
            return AmountExpression(text, minorDigits)
        }
    }
}
