package app.moneytracker.imports.zenmoney.di

import app.moneytracker.imports.zenmoney.rates.HistoricalRatesLoader
import app.moneytracker.imports.zenmoney.rates.RatesHistoryAdapter
import org.koin.core.module.Module
import org.koin.dsl.module

val zenmoneyModule: Module = module {
    includes(zenmoneyApiModule, zenmoneyMapperModule, zenmoneyImporterModule)
    single<HistoricalRatesLoader> { RatesHistoryAdapter(get()) }
}
