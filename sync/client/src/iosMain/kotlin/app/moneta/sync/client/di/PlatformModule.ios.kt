package app.moneta.sync.client.di

import app.moneta.sync.client.KeychainSyncTokenStore
import app.moneta.sync.client.PlatformSync
import app.moneta.sync.client.SyncTokenStore
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual fun syncPlatformModule(): Module = module {
    single<SyncTokenStore> { KeychainSyncTokenStore() }
    // The background refresh belongs to the app: iOS wants it registered before the launch is over.
    single<PlatformSync> { PlatformSync { } }
}
