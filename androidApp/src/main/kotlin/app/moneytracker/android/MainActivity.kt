package app.moneytracker.android

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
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
            App(databasePlatform, platformModules, onDarkThemeResolved = ::applySystemBars)
        }
    }

    /**
     * The app theme may differ from the system one: the system bar icons follow the app theme. A fixed light or dark
     * style, not `auto`: with `auto` the system puts its contrast scrim under the three-button navigation bar.
     */
    private fun applySystemBars(dark: Boolean) {
        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
}
