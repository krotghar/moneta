package app.moneytracker.core.rates.internal

import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.RateSource

/**
 * Which stored rate wins (T8): a manual rate is never overwritten by a download, an official rate
 * replaces a market one, a market rate never replaces an official one. Identical values are not
 * rewritten so that the change log does not grow on every refresh.
 */
internal object RateMergePolicy {
    fun shouldWrite(existing: ExchangeRate?, rate: FixedDecimal, source: RateSource): Boolean {
        if (existing == null || source == RateSource.MANUAL) return true
        if (existing.source == RateSource.MANUAL) return false
        if (source == RateSource.MARKET && existing.source == RateSource.CBA) return false
        return existing.source != source || existing.rate != rate
    }
}
