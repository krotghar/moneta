package app.moneta.core.rates.source.bank

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import com.ionspin.kotlin.bignum.integer.BigInteger

/**
 * Drops a side that differs from the official rate by more than [MAX_DEVIATION_PERCENT] % — rate.am shows ruble
 * rates in place of the dollar for some banks — and the rate of a currency the official source does not quote.
 * Returns the rate left (`null` when both sides are gone) and the number of dropped sides.
 */
fun FetchedBankRate.checkedAgainst(reference: Map<CurrencyCode, FixedDecimal>): Pair<FetchedBankRate?, Int> {
    val official = reference[currency]
    val buyOk = buy?.takeIf { official != null && it.isNear(official) }
    val sellOk = sell?.takeIf { official != null && it.isNear(official) }
    val dropped = (if (buy != null && buyOk == null) 1 else 0) + (if (sell != null && sellOk == null) 1 else 0)
    val rate = if (buyOk == null && sellOk == null) null else copy(buy = buyOk, sell = sellOk)
    return rate to dropped
}

/** In [BigInteger]: a garbage value of millions of drams would overflow `Long` in `difference × 100`. */
private fun FixedDecimal.isNear(official: FixedDecimal): Boolean {
    val difference = (BigInteger.fromLong(scaled) - BigInteger.fromLong(official.scaled)).abs()
    return difference * BigInteger.fromLong(100) <= BigInteger.fromLong(official.scaled) * BigInteger.fromLong(MAX_DEVIATION_PERCENT)
}

private const val MAX_DEVIATION_PERCENT = 5L
