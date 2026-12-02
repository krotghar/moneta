package app.moneta.feature.sync.di

import app.moneta.feature.sync.SyncViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Needs `syncModule` of `sync:client` for `SyncEngine`. */
val syncFeatureModule: Module = module {
    viewModel { SyncViewModel(get()) }
}
