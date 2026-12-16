package app.moneta.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavGraphBuilder
import app.moneta.core.navigation.Navigator
import app.moneta.core.rates.RatesRefresher
import app.moneta.feature.imports.di.importModule
import app.moneta.feature.imports.navigation.importGraph
import app.moneta.imports.zenmoney.di.zenmoneyModule
import app.moneta.sync.client.SyncScheduler
import org.koin.compose.koinInject
import org.koin.core.module.Module

internal actual val platformAppModules: List<Module> = listOf(zenmoneyModule, importModule)

internal actual fun NavGraphBuilder.platformDestinations(navigator: Navigator) {
    importGraph(navigator)
}

@Composable
internal actual fun PlatformWork() {
    val ratesRefresher = koinInject<RatesRefresher>()
    LaunchedEffect(ratesRefresher) { ratesRefresher.refreshIfStale() }
    val syncScheduler = koinInject<SyncScheduler>()
    LaunchedEffect(syncScheduler) { syncScheduler.run() }
}
