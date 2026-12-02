package app.moneta.core.rates.internal

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.ExchangeRateId
import app.moneta.core.rates.HistoryResult
import app.moneta.core.rates.ManualRates
import app.moneta.core.rates.RatesHistoryLoader
import kotlinx.datetime.LocalDate

internal class DefaultManualRates(
    private val store: RateStore,
    private val history: RatesHistoryLoader,
) : ManualRates {

    override suspend fun set(currency: CurrencyCode, date: LocalDate, perUnit: FixedDecimal): ExchangeRateId =
        store.writeManual(currency, date, perUnit)

    override suspend fun clear(currency: CurrencyCode, date: LocalDate): HistoryResult? {
        if (!store.deleteManual(currency, date)) return null
        return history.load(setOf(currency), date, date)
    }
}
