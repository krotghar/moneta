package app.moneta.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import app.moneta.app.App
import app.moneta.app.startAppKoin
import app.moneta.core.database.SqlJsDriver
import app.moneta.core.database.WebDatabasePlatform
import app.moneta.core.designsystem.theme.rememberFontsLoaded
import app.moneta.core.model.common.loadTimeZones
import kotlinx.browser.document
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

/** The page: sql.js, the app graph, then the app once its fonts are here; until then the page's loading screen. */
@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    loadTimeZones()
    MainScope().launch {
        try {
            val driver = SqlJsDriver.open()
            startAppKoin(WebDatabasePlatform(driver))
            seedDemo(KoinPlatform.getKoin())
            ComposeViewport(document.body!!) { WebApp() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            showStartFailure()
            throw e
        }
    }
}

@Composable
private fun WebApp() {
    if (!rememberFontsLoaded()) return
    App()
    LaunchedEffect(Unit) { hideLoadingScreen() }
}

private fun hideLoadingScreen(): Unit = js("{ document.getElementById('loading')?.remove(); }")

private fun showStartFailure(): Unit = js("{ monetaStartFailed(); }")
