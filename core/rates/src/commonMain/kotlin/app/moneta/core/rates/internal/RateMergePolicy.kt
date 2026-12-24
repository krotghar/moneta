package app.moneta.core.rates.internal

import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource

/**
 * Which stored rate wins (T8): a manual rate is never overwritten by a download, an official rate
 * replaces a market one, a market rate never replaces an official one. Identical values are not
 * rewritten so that the change log does not grow on every refresh.
 */
internal object RateMergePolicy {
    fun shouldWrite(existing: ExchangeRate?, rate: FixedDecimal, source: RateSource): Boolean =
        existing == null || replaces(existing.rate, existing.source, rate, source)

    /** Same rule against a row that is accepted for writing but not stored yet. */
    fun shouldWrite(pending: ExchangeRateInput, rate: FixedDecimal, source: RateSource): Boolean =
        replaces(pending.rate, pending.source, rate, source)

    private fun replaces(oldRate: FixedDecimal, oldSource: RateSource, rate: FixedDecimal, source: RateSource): Boolean {
        if (source == RateSource.MANUAL) return true
        if (oldSource == RateSource.MANUAL) return false
        if (source == RateSource.MARKET && oldSource == RateSource.CBA) return false
        return oldSource != source || oldRate != rate
    }
}
