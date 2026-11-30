package app.moneytracker.core.rates.source

import app.moneytracker.core.model.money.CurrencyCode
import kotlinx.datetime.LocalDate

/** Official rates (Central Bank of Armenia). Throws on network or format errors. */
interface OfficialRatesSource {
    suspend fun latest(): OfficialSnapshot

    /** Only working days are returned; currencies the bank does not quote are silently absent. */
    suspend fun range(currencies: Set<CurrencyCode>, from: LocalDate, to: LocalDate): List<FetchedRate>
}

/** Market rates, used when the official source is unavailable or does not quote a currency. */
interface MarketRatesSource {
    suspend fun latest(currency: CurrencyCode): FetchedRate
}
