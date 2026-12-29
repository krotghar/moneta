package app.moneta.sync.client.di

import app.moneta.sync.client.LandingSite
import app.moneta.sync.client.PlatformSync
import app.moneta.sync.client.SyncTokenStore
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.client.web.BroadcastTabs
import app.moneta.sync.client.web.BrowserTabs
import app.moneta.sync.client.web.LoginLinks
import app.moneta.sync.client.web.WebSessionStore
import app.moneta.sync.client.web.WebSessionTokenStore
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual val syncPlatformModule: Module = module {
    single { LandingSite(get(syncHttpClientQualifier)) }
    single { LoginLinks(get<LandingSite>()) }
    single { WebSessionStore() }
    single<SyncTokenStore> { WebSessionTokenStore(get()) }
    single<BrowserTabs> { BroadcastTabs(get<SyncEngine>()::changesOnlyHere) }
    single<PlatformSync> { PlatformSync { } }
}
