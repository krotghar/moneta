package app.moneytracker.feature.budget.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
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
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.feature.budget.di.budgetModule
import app.moneytracker.feature.budget.state.AllocateViewModel
import app.moneytracker.feature.budget.state.BudgetUiState
import app.moneytracker.feature.budget.state.BudgetViewModel
import app.moneytracker.feature.budget.ui.BudgetScreen
import app.moneytracker.feature.budget.ui.BudgetSheet
import app.moneytracker.feature.budget.ui.Endpoint
import app.moneytracker.feature.budget.ui.MoveRequest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.YearMonth
import org.jetbrains.skia.EncodedImageFormat
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import java.io.File
import java.util.Properties

/**
 * Budget screens on synthetic data in an in-memory database, so the real `~/.money-tracker` base is never
 * touched: `./gradlew :feature:budget:run`. `--args="snapshot <dir>"` writes PNGs of every screen in both themes.
 */
fun main(args: Array<String>) {
    val koin = previewKoin()
    val cafe = runBlocking { seedPreviewData(koin) }
    if (args.firstOrNull() == "snapshot") {
        snapshot(koin, cafe, File(args.getOrElse(1) { "build/budget-preview" }))
        return
    }
    application {
        val state = rememberWindowState(size = DpSize(400.dp, 860.dp))
        Window(onCloseRequest = ::exitApplication, title = "Money Tracker — бюджет (синтетика)", state = state) {
            var dark by remember { mutableStateOf(false) }
            val viewModel = remember { koin.get<BudgetViewModel> { parametersOf(PREVIEW_MONTH) } }
            MoneyTrackerTheme(darkTheme = dark) {
                Box(Modifier.fillMaxSize()) {
                    BudgetScreen(viewModel, PREVIEW_MONTH, previewAllocateViewModel(koin))
                    Switch(checked = dark, onCheckedChange = { dark = it }, modifier = Modifier.align(Alignment.BottomEnd))
                }
            }
        }
    }
}

private fun previewKoin(): Koin {
    val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = Dispatchers.IO
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MoneyTrackerDatabase.Schema,
        )
    }
    return koinApplication { modules(databaseModule(platform), budgetModule) }.koin
}

/** A fresh «Распределить» model per month, kept for as long as the preview lives. */
private fun previewAllocateViewModel(koin: Koin): @Composable (YearMonth) -> AllocateViewModel = { month ->
    remember(month) { koin.get<AllocateViewModel> { parametersOf(month) } }
}

private fun snapshot(koin: Koin, cafe: CategoryId, dir: File) {
    dir.mkdirs()
    val allocate = previewAllocateViewModel(koin)
    val screens: List<Pair<String, @Composable (BudgetViewModel) -> Unit>> = listOf(
        "budget" to { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate) },
        "envelope" to { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, initialSheet = BudgetSheet.Envelope(cafe)) },
        "free" to { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, initialSheet = BudgetSheet.Free) },
        "move" to { vm ->
            BudgetScreen(vm, PREVIEW_MONTH, allocate, initialMove = MoveRequest(from = null, to = Endpoint.Envelope(cafe), amountMinor = 630_000))
        },
        "allocate" to { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, initialAllocate = PREVIEW_MONTH) },
        "allocate-cafe" to { vm ->
            BudgetScreen(vm, PREVIEW_MONTH, allocate, initialAllocate = PREVIEW_MONTH, initialAllocateFocus = cafe)
        },
    )
    val scale = 2f
    listOf(false to "light", true to "dark").forEach { (dark, themeName) ->
        screens.forEach { (name, content) ->
            val viewModel = koin.get<BudgetViewModel> { parametersOf(PREVIEW_MONTH) }
            val keepAlive = kotlinx.coroutines.MainScope()
            keepAlive.launch { viewModel.state.collect {} }
            runBlocking { withTimeout(10_000) { viewModel.state.first { it is BudgetUiState.Ready } } }
            ImageComposeScene(width = (390 * scale).toInt(), height = (844 * scale).toInt(), density = Density(scale)) {
                MoneyTrackerTheme(darkTheme = dark) { content(viewModel) }
            }.use { scene ->
                var time = 0L
                repeat(SETTLE_FRAMES) {
                    scene.render(time)
                    time += FRAME_NANOS
                    Thread.sleep(FRAME_SLEEP_MILLIS)
                }
                val bytes = scene.render(time).encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
                File(dir, "$name-$themeName.png").writeBytes(bytes)
            }
            keepAlive.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        }
    }
    println("Snapshots: ${dir.absolutePath}")
}

private const val SETTLE_FRAMES = 40
private const val FRAME_NANOS = 50_000_000L
private const val FRAME_SLEEP_MILLIS = 20L
