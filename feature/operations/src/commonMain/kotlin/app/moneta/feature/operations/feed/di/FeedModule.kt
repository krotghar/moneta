package app.moneta.feature.operations.feed.di

import app.moneta.feature.operations.feed.OperationsFeedViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

internal val feedModule: Module = module {
    viewModel { OperationsFeedViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
}
