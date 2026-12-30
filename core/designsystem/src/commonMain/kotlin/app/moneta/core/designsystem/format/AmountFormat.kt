package app.moneta.core.designsystem.format

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money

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

/**
 * Six-per-em space (U+2006) plus word joiner (U+2060). Onest has no U+2006 (the system font draws it) and its thin space is
 * ~0.1 em, invisible in small text; the word joiner keeps a number on one line.
 */
internal const val THOUSANDS_SEPARATOR = "\u2006\u2060"
/** Six-per-em space (U+2006): thousands separator of amount input fields, where digits are proportional. */
const val INPUT_THOUSANDS_SEPARATOR = "\u2006"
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
    "JPY" to "¥",
    "GEL" to "₾",
)

/** Currency sign shown after amounts; the ISO code when the currency has no sign of its own. */
fun currencySymbol(currency: CurrencyCode): String = symbols[currency.value] ?: currency.value

/**
 * Russian money format (with [wholeUnits] — rounded to whole units, no minor digits, for `≈`): `18 400 ֏`, `−42,50 $`, `+850 000 ֏`. Thousands are separated by a
 * six-per-em space with a word joiner (U+2006 U+2060), decimals by a comma, the currency sign follows after a no-break space.
 */
fun formatAmount(exactMinor: Long, currency: CurrencyCode, sign: AmountSign, wholeUnits: Boolean = false): String {
    val amountMinor = if (wholeUnits) roundToWholeUnits(exactMinor, currency) else exactMinor
    val negative = amountMinor < 0
    val digits = amountMinor.toString().removePrefix("-")
    val minorUnits = CurrencyMinorUnits.of(currency)
    val padded = digits.padStart(minorUnits + 1, '0')
    val major = padded.dropLast(minorUnits)
    val minor = padded.takeLast(minorUnits)
    val showMinor = !wholeUnits && minorUnits > 0 && !(currency.value in hideZeroMinor && minor.all { it == '0' })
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

fun formatAmount(money: Money, sign: AmountSign, wholeUnits: Boolean = false): String =
    formatAmount(money.amountMinor, money.currency, sign, wholeUnits)

/**
 * Rounds to whole major units, half away from zero; the result is still in minor units (`12 349,50` →
 * `12 350,00`, `−0,50` → `−1,00`). With [formatAmount] `wholeUnits = true` it is the one rounding of every `≈`.
 */
fun roundToWholeUnits(amountMinor: Long, currency: CurrencyCode): Long {
    val unit = minorInUnit(currency)
    val magnitude = (kotlin.math.abs(amountMinor) + unit / 2) / unit * unit
    return if (amountMinor < 0) -magnitude else magnitude
}

/** An average or a guess: «≈ 232 700 ֏», rounded the coarser the bigger it is. */
fun nearAmount(money: Money, sign: AmountSign = AmountSign.Auto): String {
    val unit = minorInUnit(money.currency)
    val whole = kotlin.math.abs(roundToWholeUnits(money.amountMinor, money.currency) / unit)
    val step = when (whole) {
        in 0 until 100 -> 1L
        in 100 until 1_000 -> 10L
        in 1_000 until 100_000 -> 100L
        in 100_000 until 1_000_000 -> 1_000L
        else -> 10_000L
    }
    val rounded = (whole + step / 2) / step * step * if (money.amountMinor < 0) -1 else 1
    return "≈$NBSP" + formatAmount(rounded * unit, money.currency, sign, wholeUnits = true)
}

/** [nearAmount] without the currency sign. */
fun nearNumber(money: Money, sign: AmountSign = AmountSign.Auto): String = nearAmount(money, sign).substringBeforeLast(NBSP)

private fun minorInUnit(currency: CurrencyCode): Long {
    var unit = 1L
    repeat(CurrencyMinorUnits.of(currency)) { unit *= 10 }
    return unit
}

/** Groups digits by three with a six-per-em space and word joiner: `1284650` → `1 284 650`. */
fun groupThousands(digits: String, separator: String = THOUSANDS_SEPARATOR): String =
    digits.reversed().chunked(3).map { it.reversed() }.reversed().joinToString(separator)

/** Amount text for an input field: thousands separated by [INPUT_THOUSANDS_SEPARATOR] instead of the usual pair. */
fun toInputAmountText(formatted: String): String = formatted.replace(THOUSANDS_SEPARATOR, INPUT_THOUSANDS_SEPARATOR)
