package app.moneytracker.core.designsystem.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File

/**
 * Design-system showcase: `./gradlew :core:designsystem:run` opens a 390 dp wide window with a theme switch.
 * `--args="snapshot <dir>"` renders every section in both themes to PNG files instead.
 */
fun main(args: Array<String>) {
    if (args.firstOrNull() == "snapshot") {
        snapshot(File(args.getOrElse(1) { "build/showcase" }))
        return
    }
    application {
        val state = rememberWindowState(size = DpSize(420.dp, 900.dp))
        Window(onCloseRequest = ::exitApplication, title = "Money Tracker — дизайн-система", state = state) {
            var dark by remember { mutableStateOf(false) }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ShowcaseScreen(dark = dark, onDarkChange = { dark = it })
            }
        }
    }
}

private fun snapshot(dir: File) {
    dir.mkdirs()
    val scale = 2f
    val widthDp = 390
    listOf(false to "light", true to "dark").forEach { (dark, themeName) ->
        showcaseSections.forEach { (title, content) ->
            ImageComposeScene(width = (widthDp * scale).toInt(), height = (1100 * scale).toInt(), density = Density(scale)) {
                MoneyTrackerTheme(darkTheme = dark) {
                    Column(Modifier.width(widthDp.dp).background(MoneyTrackerTheme.colors.surface)) {
                        ShowcaseCard(title, title in fullBleed, content)
                    }
                }
            }.use { scene ->
                val image: Image = scene.render()
                val bytes = image.encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
                File(dir, "$title-$themeName.png").writeBytes(bytes)
            }
        }
    }
    println("Snapshots: ${dir.absolutePath}")
}
