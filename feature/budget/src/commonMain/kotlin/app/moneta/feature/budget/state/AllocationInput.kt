package app.moneta.feature.budget.state

import app.moneta.core.designsystem.format.groupThousands
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import com.ionspin.kotlin.bignum.integer.BigInteger

/** What was typed into an «Распределено» cell: the amount itself or a change of it. All in minor units. */
internal sealed interface AllocationInput {
    data class Set(val minor: Long) : AllocationInput

    data class Add(val minor: Long) : AllocationInput

    companion object {
        /**
         * `45000` sets, a leading `+` or `-` adds, `*` and `/` go first; the result is rounded once, half away from
         * zero. A space inside a number only parts its thousands. `null` — not an amount: nothing is to be written.
         */
        fun parse(text: String, minorDigits: Int): AllocationInput? {
            if (text.length > MAX_LENGTH || !spacesPartThousands(text)) return null
            val clean = normalize(text)
            if (clean.isEmpty()) return Set(0)
            val adds = clean.first() == '+' || clean.first() == '-'
            val value = Expression(clean, minorDigits).value() ?: return null
            val minor = value.roundToMinor(minorDigits, limitOf(minorDigits)) ?: return null
            return if (adds) Add(minor) else Set(minor)
        }
    }
}

/** The amount to write over [current], what the budget holds at the moment of writing. */
internal fun AllocationInput.over(current: Money?, currency: CurrencyCode): Money = when (this) {
    is AllocationInput.Set -> Money(minor, currency)
    is AllocationInput.Add -> {
        if (current != null && current.currency != currency) throw DomainException.Conflict("Сумма конверта в другой валюте")
        val sum = BigInteger.fromLong(current?.amountMinor ?: 0L) + BigInteger.fromLong(minor)
        if (sum.abs() > BigInteger.fromLong(limitOf(CurrencyMinorUnits.of(currency)))) {
            throw DomainException.InvalidInput("Слишком большая сумма")
        }
        Money(sum.longValue(exactRequired = true), currency)
    }
}

/**
 * «45 000 − 5 000 = 40 000» for an addition and «30 000 / 2 = 15 000» for an expression; `null` for a plain number, for
 * text that is not an amount and for a result that could not be written.
 */
internal fun allocationPreview(text: String, current: Money, digits: Int): String? {
    val input = AllocationInput.parse(text, digits) ?: return null
    val clean = normalize(text)
    val adds = input is AllocationInput.Add
    if (!adds && clean.none { it in OPERATORS }) return null
    val result = try {
        input.over(current, current.currency)
    } catch (_: DomainException) {
        return null
    }
    val expression = StringBuilder(if (adds) AllocateEditor.plain(current) else "")
    var number = StringBuilder()
    fun flush() {
        if (number.isEmpty()) return
        val raw = number.toString()
        expression.append(groupThousands(raw.substringBefore(',')))
        if (',' in raw) expression.append(',').append(raw.substringAfter(','))
        number = StringBuilder()
    }
    for (char in clean) {
        if (char in OPERATORS) {
            flush()
            val sign = when (char) {
                '-' -> "\u2212"
                '*' -> "\u00D7"
                else -> char.toString()
            }
            expression.append(' ').append(sign).append(' ')
        } else {
            number.append(char)
        }
    }
    flush()
    return "$expression = ${AllocateEditor.plain(result)}"
}

private const val MAX_LENGTH = 64
private const val MAX_INTEGER_DIGITS = 12
private const val MAX_WHOLE = 999_999_999_999L
private const val OPERATORS = "+-*/"
/** As typed, before [normalize]. */
private val OPERATOR_SPELLINGS = charArrayOf('+', '-', '*', '/', '\u2212', '\u2013', '\u00D7', '\u00F7')
private val GROUPED = Regex("[0-9]{1,3}( [0-9]{3})+([,.][0-9]*)?")

private fun scaleOf(minorDigits: Int): Long {
    var scale = 1L
    repeat(minorDigits) { scale *= 10 }
    return scale
}

private fun limitOf(minorDigits: Int): Long = MAX_WHOLE * scaleOf(minorDigits)

/** Several cells pasted at once must not be read as one number. */
private fun spacesPartThousands(text: String): Boolean =
    text.replace("\u2060", "").split(*OPERATOR_SPELLINGS).all { operand ->
        val number = operand.trim { it.isSpaceOrSign() }
        if (number.none { it.isSpaceOrSign() }) return@all true
        // Every kind of space counts as one, a line break and a tab do not.
        GROUPED.matches(number.map { if (it.category == CharCategory.SPACE_SEPARATOR) ' ' else it }.joinToString(""))
    }

private fun Char.isSpaceOrSign(): Boolean =
    isWhitespace() || category == CharCategory.SPACE_SEPARATOR || category == CharCategory.CURRENCY_SYMBOL

/** Without spaces of any kind and currency signs; one spelling of every operator and of the decimal separator. */
private fun normalize(text: String): String = buildString {
    for (char in text) {
        if (char.isWhitespace() || char.category == CharCategory.SPACE_SEPARATOR || char == '\u2060') continue
        if (char.category == CharCategory.CURRENCY_SYMBOL) continue
        append(
            when (char) {
                '\u2212', '\u2013' -> '-'
                '\u00D7' -> '*'
                '\u00F7' -> '/'
                '.' -> ','
                else -> char
            },
        )
    }
}

/** An exact fraction of major units; [den] is positive. */
private class Fraction(val num: BigInteger, val den: BigInteger) {
    operator fun plus(other: Fraction) = Fraction(num * other.den + other.num * den, den * other.den)
    operator fun unaryMinus() = Fraction(-num, den)
    operator fun times(other: Fraction) = Fraction(num * other.num, den * other.den)

    /** `null` for division by zero. */
    fun over(other: Fraction): Fraction? = when {
        other.num == BigInteger.ZERO -> null
        other.num < BigInteger.ZERO -> Fraction(-(num * other.den), -(den * other.num))
        else -> Fraction(num * other.den, den * other.num)
    }

    fun roundToMinor(minorDigits: Int, limit: Long): Long? {
        val scaled = num.abs() * BigInteger.fromLong(scaleOf(minorDigits))
        val two = BigInteger.fromInt(2)
        val rounded = (scaled * two + den) / (den * two)
        if (rounded > BigInteger.fromLong(limit)) return null
        val magnitude = rounded.longValue(exactRequired = true)
        return if (num < BigInteger.ZERO) -magnitude else magnitude
    }
}

/** `[sign] term (('+'|'-') term)*`, a term being numbers joined with `*` and `/`. */
private class Expression(private val text: String, private val minorDigits: Int) {
    private var position = 0

    fun value(): Fraction? {
        val negative = next("+-") == '-'
        var total = term()?.let { if (negative) -it else it } ?: return null
        while (position < text.length) {
            val operator = next("+-") ?: return null
            val term = term() ?: return null
            total += if (operator == '-') -term else term
        }
        return total
    }

    private fun term(): Fraction? {
        var result = number() ?: return null
        while (true) {
            val operator = next("*/") ?: return result
            val factor = number() ?: return null
            result = if (operator == '*') result * factor else result.over(factor) ?: return null
        }
    }

    private fun next(operators: String): Char? {
        val char = text.getOrNull(position)?.takeIf { it in operators } ?: return null
        position++
        return char
    }

    private fun number(): Fraction? {
        val whole = digits()
        if (whole.isEmpty() || whole.length > MAX_INTEGER_DIGITS) return null
        var fraction = ""
        if (next(",") != null) {
            fraction = digits()
            if (fraction.isEmpty() || fraction.length > minorDigits) return null
        }
        return Fraction(BigInteger.parseString(whole + fraction), BigInteger.TEN.pow(fraction.length))
    }

    private fun digits(): String {
        val start = position
        while (position < text.length && text[position] in '0'..'9') position++
        return text.substring(start, position)
    }
}
