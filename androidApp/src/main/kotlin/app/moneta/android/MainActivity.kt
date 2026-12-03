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
import app.moneta.core.database.AndroidDatabasePlatform
import app.moneta.core.model.common.DefaultServerAddress
import app.moneta.core.model.common.JoinLinkInbox
import app.moneta.core.model.common.ReportLoginInbox
import app.moneta.core.model.common.parseJoinLink
import app.moneta.core.model.common.parseReportLoginLink
import org.koin.dsl.module

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // After a recreation (rotation) the intent is still the old link: it was handled already.
        if (savedInstanceState == null) offerJoinLink(intent)
        val appContext = applicationContext
        setContent {
            val databasePlatform = remember { AndroidDatabasePlatform(appContext) }
            val platformModules = remember {
                listOf(
                    module {
                        single<Context> { appContext }
                        single { joinLinks }
                        single { reportLogins }
                        single<DefaultServerAddress> { DefaultServerAddress { BuildConfig.DEFAULT_SERVER_URL } }
                    },
                )
            }
            App(databasePlatform, platformModules, onDarkThemeResolved = ::applySystemBars)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        offerJoinLink(intent)
    }

    private fun offerJoinLink(intent: Intent?) {
        // Reopened from the recents: the intent is the old link, which was handled already.
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val data = intent.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
        parseJoinLink(data)?.let(joinLinks::offer)
        parseReportLoginLink(data)?.let(reportLogins::offer)
    }

    private companion object {
        // Per process, not per activity: Koin outlives the activity, so a definition must not point at one.
        val joinLinks = JoinLinkInbox()
        val reportLogins = ReportLoginInbox()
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
