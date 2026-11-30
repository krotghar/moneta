package app.moneytracker.core.designsystem.format

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.CurrencyMinorUnits
import app.moneytracker.core.model.money.Money

/** Which sign to put in front of the amount. */
enum class AmountSign {
    /** Expense: `−` (U+2212) in front of the magnitude. */
    Minus,

    /** Income: `+` in front of the magnitude. */
    Plus,

    /** Transfer: magnitude without a sign. */
    None,

    /** Balance: `−` only when the amount is negative. */
    Auto,

    /** Breakdown line: `+` when positive, `−` when negative, nothing for zero. */
    Explicit,
}

internal const val THOUSANDS_SEPARATOR = '\u00A0'
internal const val NBSP = '\u00A0'
internal const val MINUS = '\u2212'

/** Currencies shown without minor units when those are zero; the others always show all minor digits. */
private val hideZeroMinor = setOf("AMD")

private val symbols = mapOf(
    "AMD" to "֏",
    "USD" to "$",
    "EUR" to "€",
    "RUB" to "₽",
    "GBP" to "£",
    "KZT" to "₸",
    "UAH" to "₴",
    "TRY" to "₺",
)

/** Currency sign shown after amounts; the ISO code when the currency has no sign of its own. */
fun currencySymbol(currency: CurrencyCode): String = symbols[currency.value] ?: currency.value

/**
 * Russian money format: `18 400 ֏`, `−42,50 $`, `+850 000 ֏`. Thousands are separated by a
 * no-break space, decimals by a comma, the currency sign follows after a no-break space.
 */
fun formatAmount(amountMinor: Long, currency: CurrencyCode, sign: AmountSign): String {
    val negative = amountMinor < 0
    val digits = amountMinor.toString().removePrefix("-")
    val minorUnits = CurrencyMinorUnits.of(currency)
    val padded = digits.padStart(minorUnits + 1, '0')
    val major = padded.dropLast(minorUnits)
    val minor = padded.takeLast(minorUnits)
    val showMinor = minorUnits > 0 && !(currency.value in hideZeroMinor && minor.all { it == '0' })
    val prefix = when (sign) {
        AmountSign.Minus -> MINUS.toString()
        AmountSign.Plus -> "+"
        AmountSign.None -> ""
        AmountSign.Auto -> if (negative) MINUS.toString() else ""
        AmountSign.Explicit -> when {
            negative -> MINUS.toString()
            amountMinor > 0 -> "+"
            else -> ""
        }
    }
    return buildString {
        append(prefix)
        append(groupThousands(major))
        if (showMinor) append(',').append(minor)
        append(NBSP).append(currencySymbol(currency))
    }
}

fun formatAmount(money: Money, sign: AmountSign): String = formatAmount(money.amountMinor, money.currency, sign)

/** Groups digits by three with a no-break space: `1284650` → `1 284 650`. */
fun groupThousands(digits: String): String = digits.reversed().chunked(3).joinToString(THOUSANDS_SEPARATOR.toString()).reversed()
