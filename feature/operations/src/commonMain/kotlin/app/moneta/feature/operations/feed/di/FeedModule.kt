package app.moneta.feature.operations.feed.di

import app.moneta.core.model.common.SyncControl
import app.moneta.feature.operations.feed.FeedRequests
import app.moneta.feature.operations.feed.OperationsFeedViewModel
import app.moneta.feature.operations.feed.SyncButtonViewModel
import app.moneta.feature.operations.uncategorized.UncategorizedViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

internal val feedModule: Module = module {
    single { FeedRequests() }
    viewModel { OperationsFeedViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { UncategorizedViewModel(get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { SyncButtonViewModel(getOrNull() ?: SyncControl.None) }
}
