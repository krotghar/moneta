package app.moneytracker.core.rates.source.bank

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal

/** `"362.5"`, `".75"` -> the rate; empty, zero or malformed -> `null`: banks leave such cells in place of a rate. */
internal fun bankRateOrNull(text: String?): FixedDecimal? {
    val trimmed = text?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val value = try {
        FixedDecimal.parse(trimmed)
    } catch (_: NumberFormatException) {
        return null
    } catch (_: ArithmeticException) {
        return null
    }
    return value.takeIf { it.scaled > 0 }
}

/** Banks still write the old ruble code `RUR`; anything that is not a three-letter code is not a currency. */
internal fun bankCurrencyOrNull(code: String?): CurrencyCode? {
    val upper = code?.trim()?.uppercase() ?: return null
    if (upper.length != 3 || !upper.all { it in 'A'..'Z' }) return null
    return CurrencyCode(if (upper == "RUR") "RUB" else upper)
}
