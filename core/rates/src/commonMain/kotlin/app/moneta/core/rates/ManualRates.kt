package app.moneta.core.rates

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.ExchangeRateId
import kotlinx.datetime.LocalDate

interface ManualRates {
    /** [perUnit] is AMD for one unit of [currency]. Downloads never overwrite this rate. */
    suspend fun set(currency: CurrencyCode, date: LocalDate, perUnit: FixedDecimal): ExchangeRateId

    /** Removes the manual rate of that date and reloads the official one; no-op if it is not manual. */
    suspend fun clear(currency: CurrencyCode, date: LocalDate): HistoryResult?
}
