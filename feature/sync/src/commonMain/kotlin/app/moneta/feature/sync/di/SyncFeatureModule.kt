package app.moneta.feature.sync.di

import app.moneta.core.model.common.DefaultServerAddress
import app.moneta.core.model.common.SyncControl
import app.moneta.core.model.common.SyncSummary
import app.moneta.feature.sync.SyncButtonControl
import app.moneta.feature.sync.SyncViewModel
import app.moneta.feature.sync.settingsLine
import app.moneta.sync.client.engine.SyncEngine
import kotlinx.datetime.TimeZone
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import kotlin.time.Clock
import kotlinx.coroutines.flow.map

/** Needs `syncModule` of `sync:client` for `SyncEngine`. */
val syncFeatureModule: Module = module {
    viewModel { SyncViewModel(get(), getOrNull() ?: DefaultServerAddress.None, getOrNull()) }
    single<SyncSummary> {
        val engine = get<SyncEngine>()
        SyncSummary { engine.status.map { settingsLine(it, Clock.System.now(), TimeZone.currentSystemDefault()) } }
    }
    single<SyncControl> { SyncButtonControl(get(), get()) }
}
