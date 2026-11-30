package app.moneytracker.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.moneytracker.app.di.featureModules
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.databaseModule
import app.moneytracker.app.navigation.AppNavHost
import org.koin.compose.KoinApplication
import org.koin.dsl.koinConfiguration

@Composable
fun App(databasePlatform: DatabasePlatform) {
    KoinApplication(configuration = koinConfiguration { modules(listOf(appModule, databaseModule(databasePlatform)) + featureModules) }) {
        MaterialTheme {
            Surface(modifier = Modifier.fillMaxSize()) {
                AppNavHost()
            }
        }
    }
}
