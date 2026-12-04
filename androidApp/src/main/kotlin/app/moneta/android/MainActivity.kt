package app.moneta.android

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import app.moneta.app.App
import app.moneta.app.navigation.QuickEntryInbox
import app.moneta.app.navigation.quickEntryOf
import app.moneta.app.navigation.ScreenEntry
import app.moneta.app.navigation.ScreenEntryInbox
import app.moneta.core.database.AndroidDatabasePlatform
import app.moneta.core.model.common.DefaultServerAddress
import app.moneta.core.model.common.JoinLinkInbox
import app.moneta.core.model.common.parseJoinLink
import app.moneta.feature.widgets.WidgetIntents
import app.moneta.feature.widgets.di.widgetsModule
import org.koin.dsl.module

class MainActivity : ComponentActivity() {
    private val quickEntries = QuickEntryInbox()
    private val screenEntries = ScreenEntryInbox()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // After a recreation (rotation) the intent is still the old link or shortcut: it was handled already.
        if (savedInstanceState == null) offerIntent(intent)
        val appContext = applicationContext
        setContent {
            val databasePlatform = remember { AndroidDatabasePlatform(appContext) }
            val platformModules = remember {
                listOf(
                    module {
                        single<Context> { appContext }
                        single { joinLinks }
                        single<DefaultServerAddress> { DefaultServerAddress { BuildConfig.DEFAULT_SERVER_URL } }
                    },
                    widgetsModule,
                )
            }
            App(databasePlatform, platformModules, onDarkThemeResolved = ::applySystemBars, quickEntries = quickEntries, screenEntries = screenEntries)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        offerIntent(intent)
    }

    private fun offerIntent(intent: Intent?) {
        // Reopened from the recents: the intent is the old link or shortcut, which was handled already.
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString?.let(::parseJoinLink)?.let(joinLinks::offer)
            WidgetIntents.ACTION_NEW_OPERATION ->
                quickEntryOf(intent.getStringExtra(WidgetIntents.EXTRA_KIND), intent.getStringExtra(WidgetIntents.EXTRA_ACCOUNT_ID))?.let(quickEntries::offer)
            WidgetIntents.ACTION_OPEN_SCREEN ->
                ScreenEntry.of(intent.getStringExtra(WidgetIntents.EXTRA_SCREEN))?.let(screenEntries::offer)
        }
    }

    private companion object {
        // Per process, not per activity: Koin outlives the activity, so a definition must not point at one.
        val joinLinks = JoinLinkInbox()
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
