package app.moneta.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.moneta.app.App
import app.moneta.app.startAppKoin
import app.moneta.core.database.DesktopDatabasePlatform
import org.jetbrains.skia.Image
import org.koin.core.context.stopKoin
import java.io.File
import kotlin.system.exitProcess

/**
 * Launch options for manual checks: `--theme=dark|light` (default: system theme), `--phone` (390×844 window),
 * `--db=<path>` (database file instead of `~/.moneta/moneta.db`).
 */
fun main(args: Array<String>) {
    val darkTheme = when (args.optionValue("--theme")) {
        "dark" -> true
        "light" -> false
        else -> null
    }
    val phone = "--phone" in args
    val database = args.optionValue("--db")
        ?.let(::File)
        ?: File(System.getProperty("user.home"), ".moneta/moneta.db")
    startAppKoin(DesktopDatabasePlatform(database))
    // Not the default exit: the graph closes (database, HTTP client) after the window, then the process ends.
    application(exitProcessOnExit = false) {
        // Without `--phone` the window opens wide enough for the side rail and two columns (the default 800 is narrow).
        val windowState = rememberWindowState(size = if (phone) DpSize(390.dp, 844.dp) else DpSize(1280.dp, 800.dp))
        val icon = remember { BitmapPainter(loadIcon()) }
        Window(onCloseRequest = ::exitApplication, title = "moneta.", icon = icon, state = windowState) {
            App(darkTheme = darkTheme)
        }
    }
    stopKoin()
    exitProcess(0)
}

private fun Array<String>.optionValue(name: String): String? =
    firstOrNull { it.startsWith("$name=") }?.substringAfter('=')

private fun loadIcon() =
    Image.makeFromEncoded(checkNotNull(object {}.javaClass.getResourceAsStream("/icon-512.png")).use { it.readBytes() })
        .toComposeImageBitmap()
