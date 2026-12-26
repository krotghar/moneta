package app.moneta.feature.budget.preview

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
import androidx.compose.runtime.CompositionLocalProvider
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtWindowLayout
import app.moneta.core.designsystem.component.WindowLayout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.ExpectedRecurringSource
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.TodaySource
import app.moneta.feature.budget.di.budgetModule
import app.moneta.feature.budget.state.AllocateViewModel
import app.moneta.feature.budget.state.BudgetTableViewModel
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.BudgetViewModel
import app.moneta.feature.budget.state.EnvelopeMove
import app.moneta.feature.budget.state.MoveEnd
import app.moneta.feature.budget.state.MoveSide
import app.moneta.feature.budget.ui.BudgetScreen
import app.moneta.feature.budget.ui.BudgetSheet
import app.moneta.feature.budget.ui.EnvelopeEdit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth
import org.jetbrains.skia.EncodedImageFormat
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File
import java.util.Properties
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * Budget screens on synthetic data in an in-memory database, so the real `~/.moneta` base is never
 * touched: `./gradlew :feature:budget:run`. `--args="snapshot <dir>"` writes PNGs of every screen in both themes.
 */
fun main(args: Array<String>) {
    if (args.firstOrNull() == "snapshot") {
        snapshot(File(args.getOrElse(1) { "build/budget-preview" }))
        return
    }
    val scenario = PreviewScenario.entries.firstOrNull { it.argument == args.firstOrNull() } ?: PreviewScenario.Plain
    val koin = previewKoin()
    runBlocking { seedPreviewData(koin, scenario) }
    application {
        val state = rememberWindowState(size = DpSize(400.dp, 860.dp))
        Window(onCloseRequest = ::exitApplication, title = "moneta. — бюджет (синтетика)", state = state) {
            var dark by remember { mutableStateOf(false) }
            val viewModel = remember { koin.get<BudgetViewModel> { parametersOf(PREVIEW_MONTH) } }
            MonetaTheme(darkTheme = dark) {
                Box(Modifier.fillMaxSize()) {
                    // Wider than 840 dp, the window shows the wide layout.
                    MtWindowLayout(Modifier.fillMaxSize()) { BudgetScreen(viewModel, PREVIEW_MONTH, previewAllocateViewModel(koin), previewTableViewModel(koin)) }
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
            MonetaDatabase.Schema,
        )
    }
    // The last module wins: «today» is fixed, so the preview does not depend on the real date, and the clock steps by
    // a millisecond on every reading, so rows created one after another have different creation times.
    val steppingClock = object : Clock {
        private val millis = AtomicLong(PREVIEW_CLOCK_START_MILLIS)
        override fun now(): Instant = Instant.fromEpochMilliseconds(millis.getAndIncrement())
    }
    val fixed = module {
        single<TodaySource> { TodaySource { flowOf(PREVIEW_TODAY) } }
        single<Clock> { steppingClock }
        // The module of the feature is one object shared by every Koin of this process, and it keeps its singletons:
        // the service would keep reading the database of the first Koin.
        single<ExpectedRecurringSource> { PlannerExpectedRecurring(get(), get()) }
        single {
            BudgetService(
                settings = get(), accounts = get(), categories = get(), operations = get(), budget = get(),
                rates = get(), expectedRecurring = get(), recurringPlanner = get(), today = get(), computeDispatcher = Dispatchers.Default,
            )
        }
    }
    return koinApplication { modules(databaseModule(platform), budgetModule, fixed) }.koin
}

/** A fresh «Распределить» model per month, kept for as long as the preview lives. */
private fun previewAllocateViewModel(koin: Koin): @Composable (YearMonth) -> AllocateViewModel = { month ->
    remember(month) { koin.get<AllocateViewModel> { parametersOf(month) } }
}

private fun previewTableViewModel(koin: Koin): @Composable () -> BudgetTableViewModel = {
    remember { koin.get<BudgetTableViewModel>() }
}

private fun snapshot(dir: File) {
    dir.mkdirs()
    val scale = 2f
    listOf(false to "light", true to "dark").forEach { (dark, themeName) ->
        PreviewScenario.entries.forEach { scenario ->
            val koin = previewKoin()
            val categories = runBlocking { seedPreviewData(koin, scenario) }
            screensOf(scenario, categories, previewAllocateViewModel(koin), previewTableViewModel(koin)).forEach { (name, month, content, window) ->
                val viewModel = koin.get<BudgetViewModel> { parametersOf(month) }
                val keepAlive = kotlinx.coroutines.MainScope()
                keepAlive.launch { viewModel.state.collect {} }
                runBlocking { withTimeout(10_000) { viewModel.state.first { it is BudgetUiState.Ready } } }
                val size = window ?: NARROW_SIZE
                // A wide screen is drawn in the area beside the side panel of its window.
                val sidebar = WindowLayout(size.width, size.height).size?.sidebarWidth ?: 0.dp
                val area = size.width - sidebar
                ImageComposeScene(width = (area.value * scale).toInt(), height = (size.height.value * scale).toInt(), density = Density(scale)) {
                    CompositionLocalProvider(LocalWindowLayout provides WindowLayout(size.width, size.height)) {
                        MonetaTheme(darkTheme = dark) { content(viewModel) }
                    }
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
    }
    println("Snapshots: ${dir.absolutePath}")
}

/** A screen of the snapshot: the [month] its model shows, what is drawn on it, and the size of a wide window. */
private data class PreviewScreen(
    val name: String,
    val month: YearMonth,
    val content: @Composable (BudgetViewModel) -> Unit,
    val window: DpSize? = null,
)

private fun screen(name: String, month: YearMonth = PREVIEW_MONTH, content: @Composable (BudgetViewModel) -> Unit) =
    PreviewScreen(name, month, content)

/** A screen of the wide layout, named `wide-<name>`. */
private fun wideScreen(name: String, content: @Composable (BudgetViewModel) -> Unit) =
    PreviewScreen("wide-$name", PREVIEW_MONTH, content, WIDE_SIZE)

/** The card layout at the four widths of a wide window, named `shell-<width>-<name>`. */
private fun shellScreens(name: String, month: YearMonth = PREVIEW_MONTH, content: @Composable (BudgetViewModel) -> Unit) =
    SHELL_SIZES.map { PreviewScreen("shell-${it.width.value.toInt()}-$name", month, content, it) }

private val NARROW_SIZE = DpSize(390.dp, 844.dp)
private val WIDE_SIZE = DpSize(1200.dp, 800.dp)
private val SHELL_SIZES =
    listOf(DpSize(1024.dp, 800.dp), DpSize(1280.dp, 800.dp), DpSize(1440.dp, 800.dp), DpSize(1920.dp, 1080.dp))

/** The screens of the snapshot taken on the data of [scenario]; the first ones keep their names. */
private fun screensOf(
    scenario: PreviewScenario,
    categories: PreviewCategories,
    allocate: @Composable (YearMonth) -> AllocateViewModel,
    tables: @Composable () -> BudgetTableViewModel,
): List<PreviewScreen> {
    val cafe = categories.cafe
    return when (scenario) {
        PreviewScenario.Plain -> listOf(
            screen("budget") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables) },
            screen("budget-quiet-open") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialQuietOpen = true) },
            screen("envelope") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Envelope(cafe)) },
            screen("envelope-archived") { vm ->
                BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Envelope(checkNotNull(categories.archivedWithRemainder)))
            },
            screen("free") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Free) },
            screen("edit") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialEdit = EnvelopeEdit(cafe, PREVIEW_MONTH, "36300", fresh = false)) },
            screen("move-pick") { vm ->
                BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialMove = EnvelopeMove(PREVIEW_MONTH, null, MoveEnd.Envelope(cafe), "6300", picking = MoveSide.From))
            },
            screen("move") { vm ->
                BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialMove = EnvelopeMove(PREVIEW_MONTH, MoveEnd.Free, MoveEnd.Envelope(cafe), "6300"))
            },
            screen("move-minus") { vm ->
                val source = MoveEnd.Envelope(categories.subscriptions)
                BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialMove = EnvelopeMove(PREVIEW_MONTH, source, MoveEnd.Envelope(cafe), "50000", fresh = false))
            },
            screen("allocate") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialAllocate = PREVIEW_MONTH) },
            screen("allocate-cafe") { vm ->
                BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialAllocate = PREVIEW_MONTH, initialAllocateFocus = cafe)
            },
            screen("expected-plain") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Expected) },
            wideScreen("budget") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables) },
            wideScreen("envelope") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Envelope(cafe)) },
            wideScreen("edit") { vm ->
                BudgetScreen(
                    vm, PREVIEW_MONTH, allocate, tables,
                    initialSheet = BudgetSheet.Envelope(cafe),
                    initialEdit = EnvelopeEdit(cafe, PREVIEW_MONTH, "36300", fresh = false),
                )
            },
            wideScreen("move") { vm ->
                BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialMove = EnvelopeMove(PREVIEW_MONTH, MoveEnd.Free, MoveEnd.Envelope(cafe), "6300"))
            },
            wideScreen("allocate-cafe") { vm ->
                BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialAllocate = PREVIEW_MONTH, initialAllocateFocus = cafe)
            },
        ) + shellScreens("budget") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables) } +
            shellScreens("envelope") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Envelope(cafe)) } +
            shellScreens("before-start", PREVIEW_MONTH.minusMonth().minusMonth().minusMonth()) { vm ->
                BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Free)
            } +
            shellScreens("past") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialPast = true) } +
            shellScreens("archived") { vm ->
                val archived = checkNotNull(categories.archivedWithRemainder)
                BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Envelope(archived))
            } +
            shellScreens("free") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Free) } +
            shellScreens("menu") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialMenu = cafe) } +
            shellScreens("take") { vm ->
                BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Envelope(cafe), initialTake = cafe)
            } +
            // Last: a field leaving with its screen writes what is typed in it.
            shellScreens("edit") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialEditing = cafe to "+5000") }
        PreviewScenario.Covers -> listOf(
            screen("budget-covers") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables) },
            screen("expected-covers") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Expected) },
        )
        PreviewScenario.Short -> listOf(
            screen("budget-short") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables) },
            screen("expected-short") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Expected) },
        )
        PreviewScenario.Overspent -> listOf(
            screen("budget-overspent") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables) },
            screen("overspent-sheet") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Overspent) },
            wideScreen("overspent") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Overspent) },
        ) + shellScreens("overspent") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Overspent) }
        PreviewScenario.None -> listOf(
            screen("budget-none") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables) },
        ) + shellScreens("free-negative") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables) }
        PreviewScenario.Tree -> {
            val group = checkNotNull(categories.treeGroup)
            val internet = checkNotNull(categories.treeInternet)
            listOf(
                screen("budget-tree") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables) },
                screen("budget-tree-collapsed") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialCollapsed = setOf(group)) },
                screen("group-sheet") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Envelope(group)) },
                wideScreen("group") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Envelope(group)) },
                screen("child-sheet") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Envelope(internet)) },
                screen("allocate-tree") { vm ->
                    BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialAllocate = PREVIEW_MONTH, initialAllocateFocus = group)
                },
                screen("edit-pool") { vm ->
                    BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialEdit = EnvelopeEdit(group, PREVIEW_MONTH, "5000", fresh = false))
                },
            ) + shellScreens("group") { vm ->
                BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Envelope(group))
            }
        }
        PreviewScenario.TreeShort -> {
            val group = checkNotNull(categories.treeGroup)
            val internet = checkNotNull(categories.treeInternet)
            listOf(
                screen("budget-tree-short") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables) },
                screen("group-sheet-short") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Envelope(group)) },
                screen("child-sheet-short") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Envelope(internet)) },
                screen("allocate-tree-short") { vm ->
                    BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialAllocate = PREVIEW_MONTH, initialAllocateFocus = internet)
                },
                screen("free-tree-short-dec", PREVIEW_NEXT_MONTH) { vm ->
                    BudgetScreen(vm, PREVIEW_NEXT_MONTH, allocate, tables, initialSheet = BudgetSheet.Free)
                },
            )
        }
        PreviewScenario.TreeOwnMinus -> {
            val group = checkNotNull(categories.treeGroup)
            listOf(
                screen("budget-tree-own-minus") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables) },
                screen("budget-tree-own-minus-collapsed") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialCollapsed = setOf(group)) },
                screen("group-sheet-own-minus") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialSheet = BudgetSheet.Envelope(group)) },
                screen("allocate-tree-own-minus") { vm ->
                    BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialAllocate = PREVIEW_MONTH, initialAllocateFocus = group)
                },
            )
        }
        PreviewScenario.TreeNotice -> listOf(
            screen("budget-tree-notice") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables) },
        ) + shellScreens("notice") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables) }
        PreviewScenario.History -> shellScreens("history") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables) } +
            shellScreens("history-past") { vm -> BudgetScreen(vm, PREVIEW_MONTH, allocate, tables, initialPast = true) }
        PreviewScenario.Recurring -> listOf(
            screen("budget-recurring", PREVIEW_NEXT_MONTH) { vm -> BudgetScreen(vm, PREVIEW_NEXT_MONTH, allocate, tables) },
            screen("envelope-expected", PREVIEW_NEXT_MONTH) { vm ->
                BudgetScreen(vm, PREVIEW_NEXT_MONTH, allocate, tables, initialSheet = BudgetSheet.Envelope(categories.subscriptions))
            },
            screen("expected-recurring", PREVIEW_NEXT_MONTH) { vm ->
                BudgetScreen(vm, PREVIEW_NEXT_MONTH, allocate, tables, initialSheet = BudgetSheet.Expected)
            },
        )
    }
}

private const val PREVIEW_CLOCK_START_MILLIS = 1_795_000_000_000L
private const val SETTLE_FRAMES = 40
private const val FRAME_NANOS = 50_000_000L
private const val FRAME_SLEEP_MILLIS = 20L
