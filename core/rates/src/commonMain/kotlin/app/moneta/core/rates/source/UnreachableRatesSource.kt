package app.moneta.core.rates.source

import app.moneta.core.model.money.CurrencyCode
import kotlinx.datetime.LocalDate

/** The platform cannot reach the rate sources: every request fails as an unavailable source does. */
internal object UnreachableRatesSource : OfficialRatesSource, MarketRatesSource {
    override suspend fun latest(): OfficialSnapshot = unreachable()

    override suspend fun range(currencies: Set<CurrencyCode>, from: LocalDate, to: LocalDate): List<FetchedRate> =
        unreachable()

    override suspend fun latest(currency: CurrencyCode): FetchedRate = unreachable()

    private fun unreachable(): Nothing = throw RatesSourceException("Rate sources are not reachable on this platform")
}
