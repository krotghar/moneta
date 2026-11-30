package app.moneytracker.core.rates.source

import app.moneytracker.core.model.money.FixedDecimal

internal fun parseRate(text: String, nominal: Int = 1): FixedDecimal {
    val value = try {
        FixedDecimal.parse(expandExponent(text.trim()))
    } catch (e: NumberFormatException) {
        throw RatesSourceException("Malformed rate '$text'", e)
    } catch (e: ArithmeticException) {
        throw RatesSourceException("Rate out of range '$text'", e)
    }
    if (nominal <= 0) throw RatesSourceException("Malformed nominal $nominal")
    if (value.scaled <= 0) throw RatesSourceException("Rate must be positive: '$text'")
    val perUnit = (value.scaled + nominal / 2) / nominal
    if (perUnit <= 0) throw RatesSourceException("Rate '$text' per $nominal is below precision")
    return FixedDecimal(perUnit)
}

/** `4.02e+2` -> `402`, `1.5E-7` -> `0.00000015`; plain numbers pass through. */
internal fun expandExponent(text: String): String {
    val e = text.indexOfFirst { it == 'e' || it == 'E' }
    if (e < 0) return text
    val exponent = text.substring(e + 1).removePrefix("+").toIntOrNull()
        ?: throw NumberFormatException("Not a decimal number: '$text'")
    if (exponent !in -MAX_EXPONENT..MAX_EXPONENT) throw NumberFormatException("Exponent out of range: '$text'")
    val mantissa = text.substring(0, e)
    val negative = mantissa.startsWith("-")
    val unsigned = mantissa.removePrefix("-").removePrefix("+")
    val point = unsigned.indexOf('.')
    val digits = unsigned.replace(".", "")
    if (digits.isEmpty() || !digits.all { it in '0'..'9' }) throw NumberFormatException("Not a decimal number: '$text'")
    val pointPosition = (if (point < 0) unsigned.length else point) + exponent
    val body = when {
        pointPosition <= 0 -> "0." + "0".repeat(-pointPosition) + digits
        pointPosition >= digits.length -> digits + "0".repeat(pointPosition - digits.length)
        else -> digits.substring(0, pointPosition) + "." + digits.substring(pointPosition)
    }
    return if (negative) "-$body" else body
}

private const val MAX_EXPONENT = 30
