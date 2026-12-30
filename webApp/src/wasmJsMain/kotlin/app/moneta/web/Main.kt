package app.moneta.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import app.moneta.app.App
import app.moneta.app.OpenWork
import app.moneta.app.startAppKoin
import app.moneta.core.database.SqlJsDriver
import app.moneta.core.database.WebDatabasePlatform
import app.moneta.core.designsystem.component.LocalFingerOnly
import app.moneta.core.designsystem.theme.rememberFontsLoaded
import app.moneta.core.model.common.AppVersion
import app.moneta.core.model.common.loadTimeZones
import app.moneta.sync.client.web.WebSignInFlow
import app.moneta.sync.client.web.WebTabState
import app.moneta.sync.client.web.browserDeviceName
import app.moneta.sync.client.web.dropOldTabSession
import kotlinx.browser.document
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.koin.dsl.module
import org.koin.mp.KoinPlatform

/** The page: sql.js, the app graph, then the app once its fonts are here; until then the page's loading screen. */
@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    loadTimeZones()
    MainScope().launch {
        try {
            val driver = SqlJsDriver.open()
            startAppKoin(WebDatabasePlatform(driver), listOf(module { single<AppVersion> { AppVersion { WEB_VERSION } } }))
            val koin = KoinPlatform.getKoin()
            val flow = if (seedDemo(koin)) {
                null
            } else {
                WebSignInFlow(koin.get(), koin.get(), koin.get(), koin.get(), pageOrigin(), browserDeviceName(userAgent()))
                    .also {
                        launch { it.run() }
                        launch { dropOldTabSession(koin.get()) }
                    }
            }
            keepBrowserOffCtrlK()
            val mark = takeScreenLostMark()
            val work = OpenWork(mark.section)
            recoverLostScreen(work, koin.get(), mark)
            ComposeViewport(document.body!!) { WebApp(flow, work) }
            keepKeysOnCanvas()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            showStartFailure()
            throw e
        }
    }
}

/** [flow] `null` — the demo: the app on synthetic data, without the family. */
@Composable
private fun WebApp(flow: WebSignInFlow?, work: OpenWork) {
    if (!rememberFontsLoaded()) return
    val state = flow?.state?.collectAsState()?.value ?: WebTabState.Ready
    if (state == WebTabState.Ready) CompositionLocalProvider(LocalFingerOnly provides remember { fingerOnly() }) { App(openWork = work) } else WebGate(state, onRetry = { flow?.retry() })
    LaunchedEffect(Unit) { hideLoadingScreen() }
    // Compose focuses its canvas on a click only: without this the keys of a just opened page go to <body>. Again on
    // the way from the sign-in screen to the app.
    LaunchedEffect(state == WebTabState.Ready) { focusCanvasIfFree() }
}

// The API is on the same site as the page: Caddy proxies /v1/* to the sync server.
private fun pageOrigin(): String = js("window.location.origin")

/** By the main pointer: a pen or a keyboard one can take off a tablet leaves it a tablet. */
private fun fingerOnly(): Boolean = js("matchMedia('(pointer: coarse)').matches")

private fun userAgent(): String = js("window.navigator.userAgent")

private fun hideLoadingScreen(): Unit = js("{ document.getElementById('loading')?.remove(); }")

private fun showStartFailure(): Unit = js("{ monetaStartFailed(); }")

/**
 * Ctrl/Cmd+K is the app's; Chrome, Edge and Firefox would open their search bar, and a key from a text field reaches
 * Compose too late to stop them. The event goes on: only the browser's own action is cancelled.
 */
private fun keepBrowserOffCtrlK(): Unit = js(
    """{
    window.addEventListener('keydown', (event) => {
        if ((event.ctrlKey || event.metaKey) && !event.altKey && !event.shiftKey && event.code === 'KeyK') {
            event.preventDefault();
        }
    }, true);
}""",
)

/**
 * The keys to the canvas unless a field or something else on the page has them; a canvas raises no keyboard. Later: the
 * first composition can run before the canvas is in the page.
 */
private fun focusCanvasIfFree(): Unit = js(
    """{
    setTimeout(() => {
        const active = document.activeElement;
        if (active !== null && active !== document.body) return;
        // Compose puts its canvas into the shadow root of a div of its own inside the viewport element.
        const host = Array.from(document.body.querySelectorAll('div')).find((element) => element.shadowRoot);
        host?.shadowRoot.querySelector('canvas')?.focus({ preventScroll: true });
    }, 0);
}""",
)

/**
 * A text field gives its focus away (Enter → `clearFocus()`, Esc): Compose drops its hidden `<input>`, the browser puts
 * the focus on `<body>`, and keys stop reaching the canvas — the keypad and Esc are dead until a click. Here the
 * canvas takes the focus back when nothing else on the page took it.
 */
private fun keepKeysOnCanvas(): Unit = js(
    """{
    document.addEventListener('focusout', (event) => {
        const field = event.composedPath()[0];
        const root = event.target.shadowRoot;
        if (!root || !(field instanceof HTMLInputElement || field instanceof HTMLTextAreaElement)) return;
        setTimeout(() => {
            const active = document.activeElement;
            if (active !== null && active !== document.body) return;
            root.querySelector('canvas')?.focus({ preventScroll: true });
        }, 0);
    }, true);
}""",
)
