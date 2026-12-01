package app.moneytracker.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.moneytracker.app.App
import app.moneytracker.core.database.DesktopDatabasePlatform
import org.jetbrains.skia.Image
import java.io.File

/**
 * Launch options for manual checks: `--theme=dark|light` (default: system theme), `--phone` (390×844 window),
 * `--db=<path>` (database file instead of `~/.money-tracker/money-tracker.db`).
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
        ?: File(System.getProperty("user.home"), ".money-tracker/money-tracker.db")
    application {
        val windowState = if (phone) rememberWindowState(size = DpSize(390.dp, 844.dp)) else rememberWindowState()
        val icon = remember { BitmapPainter(loadIcon()) }
        Window(onCloseRequest = ::exitApplication, title = "Money Tracker", icon = icon, state = windowState) {
            App(DesktopDatabasePlatform(database), darkTheme = darkTheme)
        }
    }
}

private fun Array<String>.optionValue(name: String): String? =
    firstOrNull { it.startsWith("$name=") }?.substringAfter('=')

private fun loadIcon() =
    Image.makeFromEncoded(checkNotNull(object {}.javaClass.getResourceAsStream("/icon-512.png")).use { it.readBytes() })
        .toComposeImageBitmap()
