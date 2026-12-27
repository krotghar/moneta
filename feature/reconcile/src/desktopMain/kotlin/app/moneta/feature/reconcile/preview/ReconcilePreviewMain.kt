package app.moneta.feature.reconcile.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtWindowLayout
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.feature.reconcile.logic.FileUi
import app.moneta.feature.reconcile.logic.ReconcileEdits
import app.moneta.feature.reconcile.logic.ReconcileMemory
import app.moneta.feature.reconcile.logic.ReconcileTab
import app.moneta.feature.reconcile.logic.ReconcileViewModel
import app.moneta.feature.reconcile.logic.WideResultUi
import app.moneta.feature.reconcile.ui.ReconcileScreen
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.EncodedImageFormat
import org.koin.dsl.koinApplication
import java.io.File
import java.util.Properties

/**
 * The reconciliation screens on a synthetic statement and synthetic data in an in-memory database, so the real `~/.moneta`
 * base is never touched: `./gradlew :feature:reconcile:run`.
 * - `--args="snapshot <dir>"` writes PNGs of the screens in both themes, phone-sized and wide (`-1280`, `-1440`, `-1920`);
 * - `--args="fixture <path>"` writes the synthetic statement as a `.xls` file for the file chooser of `:desktopApp:run`.
 */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "snapshot" -> snapshot(File(args.getOrElse(1) { "build/reconcile-preview" }))
        "fixture" -> {
            val target = File(args.getOrElse(1) { "statement.xls" })
            target.writeText(previewStatementFile())
            println("Fixture: ${target.absolutePath}")
        }
        else -> window()
    }
}

private val printingNavigator = object : Navigator {
    override fun navigateTo(route: Route) = println("navigateTo $route")
    override fun navigateBack() = println("navigateBack")
}

private class PreviewSession(val viewModel: ReconcileViewModel, val memory: ReconcileMemory, val edits: ReconcileEdits)

private fun previewSession(wide: Boolean = false): PreviewSession {
    val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = Dispatchers.IO
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    val koin = koinApplication { modules(databaseModule(platform)) }.koin
    val ids = runBlocking { if (wide) seedWidePreviewData(koin) else seedPreviewData(koin) }
    val viewModel = ReconcileViewModel(
        ids.card,
        koin.get<OperationRepository>(),
        koin.get<AccountRepository>(),
        koin.get<CategoryRepository>(),
        koin.get<PayeeRepository>(),
        { flowOf(PREVIEW_TODAY) },
        koin.get<RecurringOperationRepository>(),
    )
    val edits = ReconcileEdits(
        koin.get<OperationRepository>(),
        koin.get<AccountRepository>(),
        koin.get<SavingsGoalRepository>(),
        koin.get<RecurringOperationRepository>(),
        UndoHistory(),
        CoroutineScope(Dispatchers.Unconfined),
    )
    return PreviewSession(viewModel, ReconcileMemory(), edits)
}

private fun window() {
    val session = previewSession()
    application {
        val state = rememberWindowState(size = DpSize(390.dp, 844.dp))
        Window(onCloseRequest = ::exitApplication, title = "moneta. — сверка (синтетика)", state = state) {
            var dark by remember { mutableStateOf(false) }
            MonetaTheme(darkTheme = dark) {
                MtWindowLayout(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize()) {
                        ReconcileScreen(session.viewModel, printingNavigator, session.memory, session.edits)
                        Switch(checked = dark, onCheckedChange = { dark = it }, modifier = Modifier.align(Alignment.TopEnd))
                    }
                }
            }
        }
    }
}

/** A screen of the snapshot: how the model is brought to it. */
private class Scene(val name: String, val prepare: suspend (ReconcileViewModel) -> Unit)

private suspend fun ReconcileViewModel.loaded(text: String) {
    pickedFile("statement_november.xls", text.encodeToByteArray())
    withTimeout(WAIT_MILLIS) { ui.first { it.file is FileUi.Loaded || it.file is FileUi.Error } }
}

private suspend fun ReconcileViewModel.compared(tab: ReconcileTab) {
    loaded(previewStatementFile())
    compare()
    selectTab(tab)
    withTimeout(WAIT_MILLIS) { ui.first { it.result?.tab == tab } }
}

private val scenes = listOf(
    Scene("start-empty") { },
    Scene("start-loaded") { it.loaded(previewStatementFile()) },
    Scene("start-error") { it.loaded(NOT_A_STATEMENT_TEXT) },
    Scene("result-missing-app") { it.compared(ReconcileTab.MissingApp) },
    Scene("result-missing-statement") { it.compared(ReconcileTab.MissingStatement) },
    Scene("result-matched") { it.compared(ReconcileTab.Matched) },
    Scene("sheet-missing-app-similar") {
        it.compared(ReconcileTab.MissingApp)
        it.openRow(SIMILAR_ROW_INDEX)
        withTimeout(WAIT_MILLIS) { it.ui.first { state -> state.sheet != null } }
    },
    Scene("sheet-missing-app") {
        it.compared(ReconcileTab.MissingApp)
        it.openRow(PLAIN_ROW_INDEX)
        withTimeout(WAIT_MILLIS) { it.ui.first { state -> state.sheet != null } }
    },
    Scene("sheet-missing-statement") {
        it.compared(ReconcileTab.MissingStatement)
        it.openOperation(it.ui.value.result!!.missingStatement.rows.first().id)
        withTimeout(WAIT_MILLIS) { it.ui.first { state -> state.sheet != null } }
    },
)

/** The scenes of the wide screen, over the data of [seedWidePreviewData]. */
private val wideScenes = listOf<Pair<String, suspend (PreviewSession) -> Unit>>(
    "start-empty" to { _ -> },
    "start-loaded" to { it.viewModel.loaded(previewStatementFile()) },
    "start-error" to { it.viewModel.loaded(NOT_A_STATEMENT_TEXT) },
    "result-todo" to { it.viewModel.tabled() },
    "result-all" to {
        it.viewModel.tabled()
        it.viewModel.showMatched(true)
        it.viewModel.tableWhere { table -> table.showMatched }
    },
    "result-marked" to {
        val pending = it.viewModel.tabled().pending
        it.edits.markMatched(pending).join()
        it.viewModel.showMatched(true)
        it.viewModel.tableWhere { table -> table.showMatched && table.pending.isEmpty() }
    },
    "result-done" to { session ->
        var table = session.viewModel.tabled()
        // Hiding a similar row leaves its operation on its own: one row at a time until none is left.
        while (table.visible.isNotEmpty()) {
            val row = table.visible.first()
            val statement = row.statement
            if (statement != null) {
                session.edits.ignoreRow(session.viewModel.kept, statement.rowIndex)
            } else {
                row.operation?.let { session.edits.keepOperation(session.viewModel.kept, it.id) }
            }
            table = session.viewModel.tableWhere { next -> next.visible.none { it.key == row.key } }
        }
    },
)

private suspend fun ReconcileViewModel.tabled(): WideResultUi {
    loaded(previewStatementFile())
    compare()
    return tableWhere { true }
}

private suspend fun ReconcileViewModel.tableWhere(accept: (WideResultUi) -> Boolean): WideResultUi =
    withTimeout(WAIT_MILLIS) { wide.filterNotNull().first(accept) }

private fun snapshot(dir: File) {
    dir.mkdirs()
    val themes = listOf(false to "light", true to "dark")
    themes.forEach { (dark, theme) ->
        scenes.forEach { scene ->
            val session = previewSession()
            runBlocking { scene.prepare(session.viewModel) }
            render(session, WindowLayout(390.dp, 844.dp), dark, File(dir, "${scene.name}-$theme.png"))
        }
    }
    for (layout in listOf(WindowLayout(1280.dp, 800.dp), WindowLayout(1440.dp, 900.dp), WindowLayout(1920.dp, 1080.dp))) {
        themes.forEach { (dark, theme) ->
            wideScenes.forEach { (name, prepare) ->
                val session = previewSession(wide = true)
                runBlocking { prepare(session) }
                render(session, layout, dark, File(dir, "$name-${layout.width.value.toInt()}-$theme.png"))
            }
        }
    }
    println("Snapshots: ${dir.absolutePath}")
}

private fun render(session: PreviewSession, layout: WindowLayout, dark: Boolean, file: File) {
    val scale = 2f
    val width = (layout.width.value * scale).toInt()
    val height = (layout.height.value * scale).toInt()
    ImageComposeScene(width = width, height = height, density = Density(scale)) {
        CompositionLocalProvider(LocalWindowLayout provides layout) {
            MonetaTheme(darkTheme = dark) { Frame(session) }
        }
    }.use { image ->
        var time = 0L
        repeat(SETTLE_FRAMES) {
            image.render(time)
            time += FRAME_NANOS
            Thread.sleep(FRAME_SLEEP_MILLIS)
        }
        val bytes = image.render(time).encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
        file.writeBytes(bytes)
    }
}

@Composable
private fun Frame(session: PreviewSession) =
    ReconcileScreen(session.viewModel, printingNavigator, session.memory, session.edits)

/** Rows of the synthetic file by index: 4 is the taxi with a similar operation, 7 the coffee without one. */
private const val SIMILAR_ROW_INDEX = 4
private const val PLAIN_ROW_INDEX = 7
private const val WAIT_MILLIS = 10_000L
private const val SETTLE_FRAMES = 40
private const val FRAME_NANOS = 50_000_000L
private const val FRAME_SLEEP_MILLIS = 20L
