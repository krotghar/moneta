package app.moneta.sync.client.di

import app.moneta.sync.client.LandingSite
import app.moneta.sync.client.PlatformSync
import app.moneta.sync.client.SyncTokenStore
import app.moneta.sync.client.web.SessionStorageWebSessionStore
import app.moneta.sync.client.web.WebSessionStore
import app.moneta.sync.client.web.WebSessionTokenStore
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual fun syncPlatformModule(): Module = module {
    single { LandingSite(get(syncHttpClientQualifier)) }
    single<WebSessionStore> { SessionStorageWebSessionStore() }
    single<SyncTokenStore> { WebSessionTokenStore(get()) }
    single<PlatformSync> { PlatformSync { } }
}
