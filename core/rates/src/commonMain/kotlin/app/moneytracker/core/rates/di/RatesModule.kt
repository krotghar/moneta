package app.moneytracker.core.rates.di

import app.moneytracker.core.rates.AmountPrefill
import app.moneytracker.core.rates.BankRatesRefresher
import app.moneytracker.core.rates.ManualRates
import app.moneytracker.core.rates.RateConverter
import app.moneytracker.core.rates.RatesHistoryLoader
import app.moneytracker.core.rates.RatesRefresher
import app.moneytracker.core.rates.RepositoryRateConverter
import app.moneytracker.core.rates.RepositoryTrackedCurrencies
import app.moneytracker.core.rates.TrackedCurrencies
import app.moneytracker.core.rates.internal.DailyRatesRefresher
import app.moneytracker.core.rates.internal.DefaultAmountPrefill
import app.moneytracker.core.rates.internal.DefaultBankRatesRefresher
import app.moneytracker.core.rates.internal.DefaultManualRates
import app.moneytracker.core.rates.internal.DefaultRatesHistoryLoader
import app.moneytracker.core.rates.internal.DefaultRatesRefresher
import app.moneytracker.core.rates.internal.RateStore
import app.moneytracker.core.rates.source.MarketRatesSource
import app.moneytracker.core.rates.source.OfficialRatesSource
import app.moneytracker.core.rates.source.bank.AcbaRatesSource
import app.moneytracker.core.rates.source.bank.ArdshinbankRatesSource
import app.moneytracker.core.rates.source.bank.RateAmRatesSource
import app.moneytracker.core.rates.source.cba.CbaRatesSource
import app.moneytracker.core.rates.source.market.FawazRatesSource
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import org.koin.dsl.module
import org.koin.dsl.onClose

private val ratesHttpClient = named("ratesHttpClient")

/** Needs `databaseModule` (repositories and `Clock`). */
val ratesModule: Module = module {
    single(ratesHttpClient) {
        HttpClient {
            install(HttpTimeout) {
                requestTimeoutMillis = 60_000
                connectTimeoutMillis = 15_000
            }
        }
    } onClose { it?.close() }
    single<OfficialRatesSource> { CbaRatesSource(get(ratesHttpClient)) }
    single<MarketRatesSource> { FawazRatesSource(get(ratesHttpClient)) }
    single { RateStore(get()) }
    single<TrackedCurrencies> { RepositoryTrackedCurrencies(get(), get()) }
    single<BankRatesRefresher> {
        val client = get<HttpClient>(ratesHttpClient)
        val sources = listOf(AcbaRatesSource(client), ArdshinbankRatesSource(client), RateAmRatesSource(client))
        DefaultBankRatesRefresher(sources, get(), get(), get(), get())
    }
    single<RatesRefresher> { DailyRatesRefresher(DefaultRatesRefresher(get(), get(), get(), get(), get()), get()) }
    single<AmountPrefill> { DefaultAmountPrefill(get(), get(), get(), get(), get(), get(), get()) }
    single<RatesHistoryLoader> { DefaultRatesHistoryLoader(get(), get(), get()) }
    single<ManualRates> { DefaultManualRates(get(), get()) }
    single<RateConverter> { RepositoryRateConverter(get()) }
}
