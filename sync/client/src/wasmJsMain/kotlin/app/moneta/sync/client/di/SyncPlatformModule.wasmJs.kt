package app.moneta.sync.client.di

import app.moneta.sync.client.InMemorySyncTokenStore
import app.moneta.sync.client.PlatformSync
import app.moneta.sync.client.SyncTokenStore
import org.koin.core.module.Module
import org.koin.dsl.module

// The browser keeps the token only in memory for now: a reload signs out.
internal actual val syncPlatformModule: Module = module {
    single<SyncTokenStore> { InMemorySyncTokenStore() }
    single<PlatformSync> { PlatformSync { } }
}
