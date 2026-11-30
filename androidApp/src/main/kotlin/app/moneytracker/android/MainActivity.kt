package app.moneytracker.android

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import app.moneytracker.app.App
import app.moneytracker.core.database.AndroidDatabasePlatform
import org.koin.dsl.module

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val appContext = applicationContext
        setContent {
            val databasePlatform = remember { AndroidDatabasePlatform(appContext) }
            val platformModules = remember { listOf(module { single<Context> { appContext } }) }
            App(databasePlatform, platformModules)
        }
    }
}
