package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.CurrencyMinorUnits
import app.moneytracker.core.model.money.Money
import app.moneytracker.imports.zenmoney.dto.ZenAmount

internal data class ConvertedAmount(val minor: Long, val rounded: Boolean)

private const val MAX_EXPONENT = 40

/** Rewrites a literal with an exponent (`1.0E7`, `5e-3`) as a plain decimal; plain literals pass unchanged. */
internal fun normalizeZenDecimal(literal: String): String {
    val trimmed = literal.trim()
    val expIndex = trimmed.indexOfFirst { it == 'e' || it == 'E' }
    if (expIndex < 0) return trimmed
    val exponent = trimmed.substring(expIndex + 1).removePrefix("+").toIntOrNull()
        ?: throw NumberFormatException("Not a decimal number")
    if (exponent > MAX_EXPONENT || exponent < -MAX_EXPONENT) throw NumberFormatException("Exponent is too large")
    val mantissa = trimmed.substring(0, expIndex)
    val negative = mantissa.startsWith("-")
    val unsigned = mantissa.removePrefix("-").removePrefix("+")
    val parts = unsigned.split('.')
    if (parts.size > 2) throw NumberFormatException("Not a decimal number")
    val intPart = parts[0]
    val fracPart = parts.getOrElse(1) { "" }
    if (!(intPart + fracPart).all { it in '0'..'9' } || (intPart + fracPart).isEmpty()) {
        throw NumberFormatException("Not a decimal number")
    }
    val digits = intPart + fracPart
    val pointPosition = intPart.length + exponent
    val body = when {
        pointPosition <= 0 -> "0." + "0".repeat(-pointPosition) + digits
        pointPosition >= digits.length -> digits + "0".repeat(pointPosition - digits.length)
        else -> digits.substring(0, pointPosition) + "." + digits.substring(pointPosition)
    }
    return if (negative) "-$body" else body
}

/** Missing amount is zero; an unparsable or overflowing literal gives `null`. */
internal fun ZenAmount?.toMinorOrNull(currency: CurrencyCode): ConvertedAmount? {
    if (this == null) return ConvertedAmount(0, rounded = false)
    return try {
        val normalized = normalizeZenDecimal(literal)
        val scale = CurrencyMinorUnits.of(currency)
        val fraction = normalized.substringAfter('.', "")
        val rounded = fraction.drop(scale).any { it != '0' }
        ConvertedAmount(Money.ofDecimal(normalized, currency).amountMinor, rounded)
    } catch (e: NumberFormatException) {
        null
    } catch (e: ArithmeticException) {
        null
    }
}
