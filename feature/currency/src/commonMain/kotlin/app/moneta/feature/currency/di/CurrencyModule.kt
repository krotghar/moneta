package app.moneta.feature.currency.di

import app.moneta.core.model.money.CurrencyCode
import app.moneta.feature.currency.calculator.CurrencyCalculatorViewModel
import app.moneta.feature.currency.history.CurrencyHistoryViewModel
import app.moneta.feature.currency.rates.CurrencyRatesViewModel
import app.moneta.feature.currency.wide.CurrencyCardViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val currencyModule: Module = module {
    viewModel { CurrencyRatesViewModel(get(), get(), get(), get()) }
    viewModel { CurrencyCalculatorViewModel(get(), get(), get(), get(), get(), get()) }
    viewModel { (currency: CurrencyCode) -> CurrencyHistoryViewModel(currency, get(), get(), get()) }
    viewModel { (currency: CurrencyCode) -> CurrencyCardViewModel(currency, get(), get(), get(), get()) }
}
