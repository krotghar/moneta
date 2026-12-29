package app.moneta.sync.client.di

import android.content.Context
import app.moneta.sync.client.AndroidSyncTokenStore
import app.moneta.sync.client.PlatformSync
import app.moneta.sync.client.SyncTokenStore
import app.moneta.sync.client.SyncWorker
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual fun syncPlatformModule(): Module = module {
    single<SyncTokenStore> { AndroidSyncTokenStore(get<Context>()) }
    single<PlatformSync> {
        val context = get<Context>()
        PlatformSync { SyncWorker.schedule(context) }
    }
}
