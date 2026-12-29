package app.moneta.feature.sync.di

import app.moneta.core.model.common.SyncControl
import app.moneta.core.model.common.SyncSummary
import app.moneta.core.model.common.UpdateServerAddress
import app.moneta.feature.sync.SyncButtonControl
import app.moneta.feature.sync.SyncViewModel
import app.moneta.feature.sync.settingsLine
import app.moneta.sync.client.engine.SyncEngine
import kotlinx.datetime.TimeZone
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.module
import kotlin.time.Clock
import kotlinx.coroutines.flow.map

internal const val FAMILY_SECTION = "familySection"

/** Needs `syncModule` of `sync:client` for `SyncEngine`. */
val syncFeatureModule: Module = module {
    viewModel { SyncViewModel(get(), getOrNull() ?: UpdateServerAddress.None, getOrNull(), getOrNull()) }
    // The block of «Настройки» of a wide window leaves invitation links to the sync screen: it has no inbox.
    viewModel(named(FAMILY_SECTION)) { SyncViewModel(get(), getOrNull() ?: UpdateServerAddress.None, tabs = getOrNull()) }
    single<SyncSummary> {
        val engine = get<SyncEngine>()
        SyncSummary { engine.status.map { settingsLine(it, Clock.System.now(), TimeZone.currentSystemDefault()) } }
    }
    single<SyncControl> { SyncButtonControl(get(), get()) }
}
