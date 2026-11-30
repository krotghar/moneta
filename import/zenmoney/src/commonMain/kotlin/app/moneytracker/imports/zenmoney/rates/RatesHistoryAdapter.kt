package app.moneytracker.imports.zenmoney.rates

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.rates.RatesHistoryLoader
import kotlinx.datetime.LocalDate

/**
 * Loads the official history through core:rates. The official rates are quoted against AMD, so the
 * quote currency is requested too: a rate between two foreign currencies is crossed through AMD.
 * The result is [RatesLoadResult.Loaded] only when every requested range was loaded; rates the bank
 * does not publish for a currency or period are not an error.
 */
internal class RatesHistoryAdapter(private val history: RatesHistoryLoader) : HistoricalRatesLoader {
    override suspend fun loadHistory(
        currencies: Set<CurrencyCode>,
        quote: CurrencyCode,
        from: LocalDate,
        to: LocalDate,
    ): RatesLoadResult {
        val result = history.load(currencies + quote, from, to)
        return if (result.failed.isEmpty()) RatesLoadResult.Loaded else RatesLoadResult.Unavailable
    }
}
