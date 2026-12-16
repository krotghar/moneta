package app.moneta.feature.update.di

import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.model.common.UpdateServerAddress
import app.moneta.feature.update.SqlUpdateStore
import app.moneta.feature.update.ControllerAppUpdates
import app.moneta.feature.update.UpdateController
import app.moneta.feature.update.UpdateStore
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import app.moneta.core.model.common.AppUpdates
import app.moneta.core.model.common.AppVersion
import app.moneta.core.model.common.UpdateGate
import app.moneta.feature.update.UpdatePlatform
import kotlinx.datetime.TimeZone
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import org.koin.dsl.module
import org.koin.dsl.onClose

private val updateHttpClient = named("updateHttpClient")
private val updateScope = named("updateScope")

/** Needs `databaseModule`; the update server address comes from the app (`UpdateServerAddress`). */
val updateModule: Module = module {
    includes(platformUpdateModule())
    single(updateHttpClient) {
        HttpClient {
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 30_000
            }
        }
    } onClose { it?.close() }
    single<UpdateStore> { SqlUpdateStore(get<MonetaDatabase>().settingQueries, get<DatabasePlatform>().dispatcher) }
    single(updateScope) { CoroutineScope(SupervisorJob() + Dispatchers.Default) } onClose { it?.cancel() }
    single {
        UpdateController(
            get(updateHttpClient),
            getOrNull() ?: UpdateServerAddress.None,
            get(),
            get(),
            get(),
            get(updateScope),
        )
    }
    single<AppVersion> {
        val platform = get<UpdatePlatform>()
        AppVersion { platform.currentVersionName() }
    }
    single<UpdateGate> {
        // Lazy: the sync engine needs this gate, and the controller is built only on first use.
        val controller = lazy { get<UpdateController>() }
        object : UpdateGate {
            override suspend fun blocksSync(): Boolean = controller.value.blocksSync()

            override fun onServerOutdated() = controller.value.onServerOutdated()
        }
    }
    single<AppUpdates> { ControllerAppUpdates(get(), get(), get(), { TimeZone.currentSystemDefault() }) }
}
