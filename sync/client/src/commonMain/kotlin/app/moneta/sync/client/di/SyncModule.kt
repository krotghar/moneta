package app.moneta.sync.client.di

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.model.common.AppVersion
import app.moneta.core.model.common.AuthorDirectory
import app.moneta.core.model.common.ProblemReports
import app.moneta.core.model.common.DefaultServerAddress
import app.moneta.core.model.common.SyncServerAddress
import app.moneta.core.model.common.UpdateGate
import app.moneta.core.model.common.WebSignIn
import app.moneta.core.model.common.resolveServerAddress
import app.moneta.core.model.common.FamilyMembership
import app.moneta.sync.client.engine.SyncStatus
import kotlinx.coroutines.flow.map
import app.moneta.core.rates.ServerRates
import app.moneta.sync.client.FamilyAuthorDirectory
import app.moneta.sync.client.ServerRatesAdapter
import app.moneta.sync.client.SyncProblemReports
import app.moneta.sync.client.SyncScheduler
import app.moneta.sync.client.SyncWebSignIn
import app.moneta.sync.client.api.KtorSyncApi
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.api.syncHttpClient
import app.moneta.sync.client.engine.SyncEngine
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import org.koin.dsl.module
import org.koin.dsl.onClose

private val syncHttpClientQualifier = named("syncHttpClient")

/** Needs `databaseModule` and `ratesModule`; the platform part binds `SyncTokenStore` and `PlatformSync`. */
val syncModule: Module = module {
    includes(syncPlatformModule)
    single(syncHttpClientQualifier) {
        syncHttpClient()
    } onClose { it?.close() }
    single<SyncApi> { KtorSyncApi(get(syncHttpClientQualifier)) }
    single {
        SyncEngine(get(), get<SqlDriver>(), get(), get(), get(), get<DatabasePlatform>().dispatcher, updateGate = getOrNull() ?: UpdateGate.None)
    }
    single { SyncScheduler(get(), get(), get<DatabasePlatform>().dispatcher, get()) }
    single<ServerRates> { ServerRatesAdapter(get(), get()) }
    single<AuthorDirectory> { FamilyAuthorDirectory(get()) }
    single<FamilyMembership> {
        val engine = get<SyncEngine>()
        FamilyMembership { engine.status.map { it is SyncStatus.Connected || it is SyncStatus.Outdated } }
    }
    single<SyncServerAddress> {
        val engine = get<SyncEngine>()
        val builtIn = getOrNull<DefaultServerAddress>() ?: DefaultServerAddress.None
        SyncServerAddress { resolveServerAddress(engine.serverUrl(), builtIn.get()) }
    }
    single<ProblemReports> { SyncProblemReports(get(), get(), getOrNull() ?: AppVersion.None) }
    single<WebSignIn> { SyncWebSignIn(get()) }
}

internal expect val syncPlatformModule: Module
