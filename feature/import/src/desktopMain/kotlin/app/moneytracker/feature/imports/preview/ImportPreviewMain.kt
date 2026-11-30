package app.moneytracker.feature.imports.preview

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.feature.imports.ui.ImportActions
import app.moneytracker.feature.imports.ui.ImportScreen
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Desktop preview of the import screens.
 *
 * `./gradlew :feature:import:run --args="snapshot <dir>"` writes `<state>-light|dark.png` for every state in
 * [previewStates]; `--args="live"` opens a window with the real flow on a temporary database (see [runLive]).
 */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "snapshot" -> snapshot(File(args.getOrElse(1) { "build/import-preview" }))
        "live" -> runLive()
        else -> {
            System.err.println("Usage: snapshot <dir> | live")
            kotlin.system.exitProcess(2)
        }
    }
}

private fun snapshot(dir: File) {
    dir.mkdirs()
    val scale = 2f
    val widthDp = 390
    listOf(false to "light", true to "dark").forEach { (dark, themeName) ->
        previewStates.forEach { preview ->
            ImageComposeScene(
                width = (widthDp * scale).toInt(),
                height = (preview.heightDp * scale).toInt(),
                density = Density(scale),
            ) {
                MoneyTrackerTheme(darkTheme = dark) {
                    ImportScreen(
                        state = preview.state,
                        tokenSaveFailed = preview.tokenSaveFailed,
                        tokenText = preview.tokenText,
                        onTokenTextChange = {},
                        actions = ImportActions(),
                        modifier = Modifier,
                    )
                }
            }.use { scene ->
                val bytes = scene.render().encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
                File(dir, "${preview.name}-$themeName.png").writeBytes(bytes)
            }
        }
    }
    println("Snapshots: ${dir.absolutePath}")
}
