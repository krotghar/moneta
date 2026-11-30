package app.moneytracker.feature.imports.di

import app.moneytracker.feature.imports.ImportViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val importModule: Module = module {
    viewModel { ImportViewModel(get(), get(), get(), get(), get()) }
}
