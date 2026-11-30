package app.moneytracker.desktop

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import app.moneytracker.app.App
import app.moneytracker.core.database.DesktopDatabasePlatform
import java.io.File

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "Money Tracker") {
        App(DesktopDatabasePlatform(File(System.getProperty("user.home"), ".money-tracker/money-tracker.db")))
    }
}
