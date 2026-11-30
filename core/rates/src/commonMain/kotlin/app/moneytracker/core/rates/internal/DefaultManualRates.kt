package app.moneytracker.core.rates.internal

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.rates.HistoryResult
import app.moneytracker.core.rates.ManualRates
import app.moneytracker.core.rates.RatesHistoryLoader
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
