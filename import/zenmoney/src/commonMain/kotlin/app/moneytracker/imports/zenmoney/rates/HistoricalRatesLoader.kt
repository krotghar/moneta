package app.moneytracker.imports.zenmoney.rates

import app.moneytracker.core.model.money.CurrencyCode
import kotlinx.datetime.LocalDate

sealed interface RatesLoadResult {
    data object Loaded : RatesLoadResult
    data object Unavailable : RatesLoadResult
}

fun interface HistoricalRatesLoader {
    suspend fun loadHistory(
        currencies: Set<CurrencyCode>,
        quote: CurrencyCode,
        from: LocalDate,
        to: LocalDate,
    ): RatesLoadResult
}

object UnavailableHistoricalRates : HistoricalRatesLoader {
    override suspend fun loadHistory(
        currencies: Set<CurrencyCode>,
        quote: CurrencyCode,
        from: LocalDate,
        to: LocalDate,
    ): RatesLoadResult = RatesLoadResult.Unavailable
}
