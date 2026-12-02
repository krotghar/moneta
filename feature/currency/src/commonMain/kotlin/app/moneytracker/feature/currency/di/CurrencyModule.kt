package app.moneytracker.feature.currency.di

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.feature.currency.calculator.CurrencyCalculatorViewModel
import app.moneytracker.feature.currency.history.CurrencyHistoryViewModel
import app.moneytracker.feature.currency.rates.CurrencyRatesViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val currencyModule: Module = module {
    viewModel { CurrencyRatesViewModel(get(), get(), get(), get()) }
    viewModel { CurrencyCalculatorViewModel(get(), get(), get(), get(), get(), get()) }
    viewModel { (currency: CurrencyCode) -> CurrencyHistoryViewModel(currency, get(), get(), get()) }
}
