package app.moneta.app

import androidx.compose.foundation.isSystemInDarkTheme
import app.moneta.app.navigation.QuickEntryInbox
import app.moneta.app.navigation.ScreenEntryInbox
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import app.moneta.app.di.featureModules
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.app.navigation.AppShell
import app.moneta.core.model.account.goal.AccountGoalAdopter
import app.moneta.core.model.recurring.FutureOperationConverter
import app.moneta.core.model.recurring.KeptPayments
import app.moneta.core.rates.RatesRefresher
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.analytics.state.AnalyticsSession
import app.moneta.feature.backup.settings.ColorSource
import app.moneta.feature.backup.settings.ColorSourcePreference
import app.moneta.feature.backup.settings.ThemeMode
import app.moneta.feature.backup.settings.ThemePreference
import app.moneta.feature.update.UpdateController
import app.moneta.feature.update.ui.ForceUpdateScreen
import app.moneta.sync.client.di.syncModule
import org.koin.compose.koinInject
import org.koin.core.context.startKoin
import org.koin.core.module.Module

/** Starts the app graph once per process, before any UI or background work: Android `Application`, desktop and web `main`. */
fun startAppKoin(databasePlatform: DatabasePlatform, platformModules: List<Module> = emptyList()) {
    startKoin {
        modules(listOf(appModule, databaseModule(databasePlatform), ratesModule, syncModule) + featureModules + platformAppModules + platformModules)
    }
}

/** Needs the graph of [startAppKoin]. */
@Composable
fun App(
    darkTheme: Boolean? = null,
    onDarkThemeResolved: (Boolean) -> Unit = {},
    quickEntries: QuickEntryInbox? = null,
    screenEntries: ScreenEntryInbox? = null,
    openWork: OpenWork? = null,
) {
    val updates = koinInject<UpdateController>()
    LaunchedEffect(updates) { updates.checkOnStart() }
    // Until the stored answer is read, nothing starts; a too old version runs neither sync nor the local writers.
    val updateRequired by updates.required.collectAsState()
    if (updateRequired == false) AppWork()
    val themePreference = koinInject<ThemePreference>()
    val themeMode by remember(themePreference) { themePreference.observe() }
        .collectAsState(themePreference.cached())
    val colorSourcePreference = koinInject<ColorSourcePreference>()
    val colorSource by remember(colorSourcePreference) { colorSourcePreference.observe() }
        .collectAsState(colorSourcePreference.cached())
    val systemDark = isSystemInDarkTheme()
    // An explicit `darkTheme` (the desktop `--theme` option) overrides the stored choice.
    val dark = darkTheme ?: when (themeMode) {
        null, ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    SideEffect { onDarkThemeResolved(dark) }
    MonetaTheme(darkTheme = dark, dynamicColor = (colorSource ?: ColorSource.Wallpaper) == ColorSource.Wallpaper) {
        Surface(modifier = Modifier.fillMaxSize(), color = MonetaTheme.colors.surface) {
            // Until the stored mode and colors are read, show only the background: no flash of the wrong theme.
            if (darkTheme != null || (themeMode != null && colorSource != null)) {
                when (updateRequired) {
                    null -> Unit
                    true -> ForceUpdateScreen()
                    false -> if (openWork?.closed != true) AppShell(quickEntries, screenEntries, openWork)
                }
            }
        }
    }
}

/** Work of the running app: sync, rates and the local writers. */
@Composable
private fun AppWork() {
    val ratesRefresher = koinInject<RatesRefresher>()
    LaunchedEffect(ratesRefresher) { ratesRefresher.refreshIfStale() }
    PlatformWork()
    val futureOperations = koinInject<FutureOperationConverter>()
    LaunchedEffect(futureOperations) { futureOperations.run() }
    val keptPayments = koinInject<KeptPayments>()
    LaunchedEffect(keptPayments) { keptPayments.run() }
    val accountGoals = koinInject<AccountGoalAdopter>()
    LaunchedEffect(accountGoals) { accountGoals.run() }
    val analytics = koinInject<AnalyticsSession>()
    LaunchedEffect(analytics) { analytics.prewarm() }
}
