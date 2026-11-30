package app.moneytracker.core.model.money

import com.ionspin.kotlin.bignum.integer.BigInteger

internal fun pow10(exponent: Int): BigInteger = BigInteger.TEN.pow(exponent)

/**
 * Parses `[+-]digits[.digits]` into an integer scaled by 10^[scale], rounding half away from zero.
 * Throws [NumberFormatException] for malformed input.
 */
internal fun parseScaledDecimal(value: String, scale: Int): BigInteger {
    val trimmed = value.trim()
    val negative = trimmed.startsWith("-")
    val unsigned = trimmed.removePrefix("-").removePrefix("+")
    val parts = unsigned.split('.')
    if (parts.size > 2) throw NumberFormatException("Not a decimal number: '$value'")
    val intPart = parts[0]
    val fracPart = parts.getOrElse(1) { "" }
    if (intPart.isEmpty() && fracPart.isEmpty()) throw NumberFormatException("Not a decimal number: '$value'")
    if (!intPart.all { it in '0'..'9' } || !fracPart.all { it in '0'..'9' }) {
        throw NumberFormatException("Not a decimal number: '$value'")
    }
    val kept = fracPart.take(scale).padEnd(scale, '0')
    val roundUp = fracPart.length > scale && fracPart[scale] >= '5'
    var magnitude = BigInteger.parseString(intPart.ifEmpty { "0" } + kept, 10)
    if (roundUp) magnitude += BigInteger.ONE
    return if (negative) magnitude.negate() else magnitude
}

internal fun BigInteger.toLongExact(): Long =
    try {
        longValue(exactRequired = true)
    } catch (e: ArithmeticException) {
        throw ArithmeticException("Value does not fit into Long")
    }

/** Divides [numerator] by [denominator] rounding half away from zero. */
internal fun divideRoundHalfAwayFromZero(numerator: BigInteger, denominator: BigInteger): BigInteger {
    val (quotient, remainder) = numerator.divrem(denominator)
    val twiceRemainder = remainder.abs() * BigInteger.TWO
    if (twiceRemainder < denominator.abs()) return quotient
    val negative = numerator.isNegative != denominator.isNegative
    return if (negative) quotient - BigInteger.ONE else quotient + BigInteger.ONE
}
