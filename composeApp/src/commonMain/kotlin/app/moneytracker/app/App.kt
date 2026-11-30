package app.moneytracker.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import app.moneytracker.app.di.featureModules
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.databaseModule
import app.moneytracker.app.navigation.AppNavHost
import app.moneytracker.core.rates.RatesRefresher
import app.moneytracker.core.rates.di.ratesModule
import app.moneytracker.imports.zenmoney.di.zenmoneyModule
import org.koin.compose.KoinApplication
import org.koin.compose.koinInject
import org.koin.core.module.Module
import org.koin.dsl.koinConfiguration

@Composable
fun App(databasePlatform: DatabasePlatform, platformModules: List<Module> = emptyList()) {
    KoinApplication(
        configuration = koinConfiguration {
            modules(listOf(appModule, databaseModule(databasePlatform), ratesModule, zenmoneyModule) + featureModules + platformModules)
        },
    ) {
        val ratesRefresher = koinInject<RatesRefresher>()
        LaunchedEffect(ratesRefresher) { ratesRefresher.refreshIfStale() }
        MaterialTheme {
            Surface(modifier = Modifier.fillMaxSize()) {
                AppNavHost()
            }
        }
    }
}
