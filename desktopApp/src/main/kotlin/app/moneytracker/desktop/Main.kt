package app.moneytracker.desktop

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import app.moneytracker.app.App

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "Money Tracker") {
        App()
    }
}
