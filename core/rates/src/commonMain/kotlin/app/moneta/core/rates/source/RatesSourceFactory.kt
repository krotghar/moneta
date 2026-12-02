package app.moneta.core.rates.source

import app.moneta.core.rates.source.bank.AcbaRatesSource
import app.moneta.core.rates.source.bank.ArdshinbankRatesSource
import app.moneta.core.rates.source.bank.BankRatesSource
import app.moneta.core.rates.source.bank.RateAmRatesSource
import app.moneta.core.rates.source.cba.CbaRatesSource
import app.moneta.core.rates.source.market.FawazRatesSource
import io.ktor.client.HttpClient

/** Builds the rate sources for a host that does not use the Koin module (the sync server). */
object RatesSourceFactory {
    fun official(client: HttpClient): OfficialRatesSource = CbaRatesSource(client)

    fun market(client: HttpClient): MarketRatesSource = FawazRatesSource(client)

    /** In order of preference: a bank's own API first, the aggregator last. */
    fun banks(client: HttpClient): List<BankRatesSource> =
        listOf(AcbaRatesSource(client), ArdshinbankRatesSource(client), RateAmRatesSource(client))
}
