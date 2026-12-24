package app.moneta.core.rates.di

import app.moneta.core.rates.AmountPrefill
import app.moneta.core.rates.BankRatesRefresher
import app.moneta.core.rates.ManualRates
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RatesHistoryLoader
import app.moneta.core.rates.RatesRefresher
import app.moneta.core.rates.RepositoryRateConverter
import app.moneta.core.rates.RepositoryTrackedCurrencies
import app.moneta.core.rates.ServerRatesWriter
import app.moneta.core.rates.TrackedCurrencies
import app.moneta.core.rates.internal.DailyRatesRefresher
import app.moneta.core.rates.internal.DefaultAmountPrefill
import app.moneta.core.rates.internal.DefaultBankRatesRefresher
import app.moneta.core.rates.internal.DefaultManualRates
import app.moneta.core.rates.internal.DefaultRatesHistoryLoader
import app.moneta.core.rates.internal.DefaultRatesRefresher
import app.moneta.core.rates.internal.DefaultServerRatesWriter
import app.moneta.core.rates.internal.RateStore
import app.moneta.core.rates.net.NetworkErrors
import app.moneta.core.rates.source.MarketRatesSource
import app.moneta.core.rates.source.OfficialRatesSource
import app.moneta.core.rates.source.UnreachableRatesSource
import app.moneta.core.rates.source.bank.AcbaRatesSource
import app.moneta.core.rates.source.bank.ArdshinbankRatesSource
import app.moneta.core.rates.source.bank.RateAmRatesSource
import app.moneta.core.rates.source.cba.CbaRatesSource
import app.moneta.core.rates.source.market.FawazRatesSource
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import org.koin.dsl.module
import org.koin.dsl.onClose

private val ratesHttpClient = named("ratesHttpClient")

/** Needs `databaseModule` (repositories and `Clock`). */
val ratesModule: Module = newRatesModule()

/** A new [Module] on each call: Koin keeps a singleton inside its module, so graphs living side by side need their own. */
fun newRatesModule(): Module = module {
    single(ratesHttpClient) {
        HttpClient {
            install(HttpTimeout) {
                requestTimeoutMillis = 60_000
                connectTimeoutMillis = 15_000
            }
            install(NetworkErrors)
        }
    } onClose { it?.close() }
    single<OfficialRatesSource> { if (rateSourcesReachable) CbaRatesSource(get(ratesHttpClient)) else UnreachableRatesSource }
    single<MarketRatesSource> { if (rateSourcesReachable) FawazRatesSource(get(ratesHttpClient)) else UnreachableRatesSource }
    single { RateStore(get()) }
    single<TrackedCurrencies> { RepositoryTrackedCurrencies(get(), get()) }
    single<BankRatesRefresher> {
        val client = get<HttpClient>(ratesHttpClient)
        val sources = if (rateSourcesReachable) {
            listOf(AcbaRatesSource(client), ArdshinbankRatesSource(client), RateAmRatesSource(client))
        } else {
            emptyList()
        }
        DefaultBankRatesRefresher(sources, get(), get(), get(), get())
    }
    single<RatesRefresher> { DailyRatesRefresher(DefaultRatesRefresher(get(), get(), get(), get(), get()), get(), getOrNull()) }
    single<ServerRatesWriter> { DefaultServerRatesWriter(get(), get()) }
    single<AmountPrefill> { DefaultAmountPrefill(get(), get(), get(), get(), get(), get(), get()) }
    single<RatesHistoryLoader> { DefaultRatesHistoryLoader(get(), get(), get()) }
    single<ManualRates> { DefaultManualRates(get(), get()) }
    single<RateConverter> { RepositoryRateConverter(get()) }
}
