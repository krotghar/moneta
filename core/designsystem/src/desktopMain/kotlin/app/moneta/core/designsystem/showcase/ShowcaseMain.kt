package app.moneta.core.designsystem.showcase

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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.moneta.core.designsystem.table.MtTableState
import app.moneta.core.designsystem.table.rememberMtTableState
import app.moneta.core.designsystem.theme.MonetaTheme
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File

/**
 * Design-system showcase: `./gradlew :core:designsystem:run` opens a 390 dp wide window with a theme switch.
 * `--args="wide"` opens the table of the wide layout; `--args="snapshot <dir>"` renders every section in both themes to PNG files instead.
 */
fun main(args: Array<String>) {
    if (args.firstOrNull() == "snapshot") {
        snapshot(File(args.getOrElse(1) { "build/showcase" }))
        return
    }
    if (args.firstOrNull() == "wide") {
        application {
            val state = rememberWindowState(size = DpSize(1200.dp, 800.dp))
            Window(onCloseRequest = ::exitApplication, title = "moneta. — таблица", state = state) {
                MonetaTheme { TableShowcase() }
            }
        }
        return
    }
    application {
        val state = rememberWindowState(size = DpSize(420.dp, 900.dp))
        Window(onCloseRequest = ::exitApplication, title = "moneta. — дизайн-система", state = state) {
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
                MonetaTheme(darkTheme = dark) {
                    Column(Modifier.width(widthDp.dp).background(MonetaTheme.colors.surface)) {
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
    snapshotShell(dir)
    snapshotTable(dir)
    println("Snapshots: ${dir.absolutePath}")
}

/** The table needs a wide window: groups, a marked row, the current one, a hovered cell and a field in edit. */
private fun snapshotTable(dir: File) {
    listOf(false to "light", true to "dark").forEach { (dark, themeName) ->
        lateinit var table: MtTableState<String>
        ImageComposeScene(width = 1800, height = 800, density = Density(2f)) {
            MonetaTheme(darkTheme = dark) {
                table = rememberMtTableState()
                TableShowcase(table, count = 40)
            }
        }.use { scene ->
            var time = 0L
            fun frames() = repeat(20) {
                time += 16_000_000L
                scene.render(time)
                Thread.sleep(5)
            }
            frames()
            table.select(table.selection.toggle(table.view.rows, "r2").toggle(table.view.rows, "r5"))
            table.edit("r3", "sum")
            // The category cell of the second row: hovered and framed.
            scene.sendPointerEvent(PointerEventType.Move, Offset(table.view.slots[3].x + 60f, table.view.origin.y + 1.5f * table.view.rowPx))
            frames()
            val bytes = scene.render(time).encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
            File(dir, "Table-$themeName.png").writeBytes(bytes)
        }
    }
}
