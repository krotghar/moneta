package app.moneytracker.feature.operations.feed.di

import app.moneytracker.feature.operations.feed.NoPlannedOperations
import app.moneytracker.feature.operations.feed.OperationsFeedViewModel
import app.moneytracker.feature.operations.feed.PlannedOperationsSource
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

internal val feedModule: Module = module {
    // Replaced by recurring operations (3.1).
    single<PlannedOperationsSource> { NoPlannedOperations }
    viewModel { OperationsFeedViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
}
