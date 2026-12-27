package app.moneta.feature.operations.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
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
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.MtWindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.common.AppCalendar
import app.moneta.core.model.common.AuthorDirectory
import app.moneta.core.model.common.SyncControl
import app.moneta.core.model.common.TodaySource
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.operations.di.operationsModule
import app.moneta.feature.operations.feed.FeedRoute
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.todayIn
import org.jetbrains.skia.EncodedImageFormat
import org.koin.compose.KoinIsolatedContext
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File
import java.util.Properties
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Clock
import kotlin.time.Instant

/** A screen of the preview: shown in the `run` window by [name] and written by `snapshot`. */
internal class PreviewScreen(
    val name: String,
    val height: Int = 844,
    /** 390 — a phone; from 840 (with [height] from 480) — the wide layout of W3.0. */
    val width: Int = 390,
    val today: LocalDate = PREVIEW_TODAY,
    val content: @Composable (KoinApplication) -> Unit,
)

/** Navigation of the preview goes nowhere: the screens are looked at one by one. */
internal object PreviewNavigator : Navigator {
    override fun navigateTo(route: Route) = println("Preview: navigate to $route")
    override fun navigateBack() = println("Preview: navigate back")
}

private fun allPreviews(): List<PreviewScreen> = feedPreviews() + wideFeedPreviews() + postPreviews() + recurringPreviews() + entryPreviews()

/**
 * The «Операции» screens and recurring rules on synthetic data in an in-memory database (the real `~/.moneta` is never
 * touched): `./gradlew :feature:operations:run [--args="<screen>"]` — a window with a theme switch;
 * `--args="snapshot <dir> [screen…]"` writes PNGs of every screen (or the named ones) in both themes;
 * `--args="seed <file>"` writes the same data, dated from the real today, into a new database file for
 * `:desktopApp:run --args="--db=<file> --phone"`.
 */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "snapshot" -> return snapshot(File(args.getOrElse(1) { "build/operations-preview" }), args.drop(2).toSet())
        "seed" -> return seedFile(File(args[1]))
    }
    val screen = allPreviews().firstOrNull { it.name == args.firstOrNull() }
    val today = screen?.today ?: PREVIEW_TODAY
    val app = previewKoin(today)
    runBlocking { seedPreviewData(app.koin, today) }
    application {
        val state = rememberWindowState(size = screen?.let { DpSize(it.width.dp, it.height.dp) } ?: DpSize(400.dp, 860.dp))
        Window(onCloseRequest = ::exitApplication, title = "moneta. — операции (синтетика)", state = state) {
            var dark by remember { mutableStateOf(false) }
            PreviewFrame(app, dark) {
                Box(Modifier.fillMaxSize()) {
                    if (screen != null) screen.content(app) else FeedRoute(PreviewNavigator)
                    Switch(checked = dark, onCheckedChange = { dark = it }, modifier = Modifier.align(Alignment.BottomEnd))
                }
            }
        }
    }
}

@Composable
private fun PreviewFrame(app: KoinApplication, dark: Boolean, content: @Composable () -> Unit) {
    val owner = remember {
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    }
    KoinIsolatedContext(context = app) {
        CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
            MonetaTheme(darkTheme = dark) {
                // The width of the window decides the layout, as in the app: a wider window gets the rail-less two columns.
                Surface(color = MonetaTheme.colors.surface) { MtWindowLayout { content() } }
            }
        }
    }
}

private fun seedFile(file: File) {
    require(!file.exists()) { "$file already exists" }
    val today = Clock.System.todayIn(AppCalendar.timeZone)
    val app = previewKoin(today, url = "jdbc:sqlite:${file.absolutePath}")
    runBlocking { seedPreviewData(app.koin, today) }
    app.close()
    println("Seeded: ${file.absolutePath}")
}

private fun previewKoin(today: LocalDate, url: String = JdbcSqliteDriver.IN_MEMORY): KoinApplication {
    val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = Dispatchers.IO
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            url,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    // «Today» is fixed so the preview does not depend on the real date; the clock steps by a millisecond on every
    // reading, so rows created one after another have different creation times.
    val steppingClock = object : Clock {
        private val millis = AtomicLong(if (today == PREVIEW_TODAY) PREVIEW_CLOCK_START_MILLIS else today.atStartOfDayIn(AppCalendar.timeZone).toEpochMilliseconds())
        override fun now(): Instant = Instant.fromEpochMilliseconds(millis.getAndIncrement())
    }
    val fixed = module {
        single<TodaySource> { TodaySource { flowOf(today) } }
        single<Clock> { steppingClock }
        single { PreviewSyncControl() }
        single { PreviewAuthors() }
        single { UndoHistory() }
        single<AuthorDirectory> { get<PreviewAuthors>() }
        single<SyncControl> { get<PreviewSyncControl>() }
        single {
            BudgetService(
                settings = get(), accounts = get(), categories = get(), operations = get(), budget = get(), rates = get(),
                expectedRecurring = PlannerExpectedRecurring(get(), get()), recurringPlanner = get(), today = get(),
                computeDispatcher = Dispatchers.Default,
            )
        }
    }
    return koinApplication { modules(databaseModule(platform), ratesModule, operationsModule, fixed) }
}

private fun snapshot(dir: File, only: Set<String>) {
    dir.mkdirs()
    val scale = 2f
    val screens = allPreviews().filter { only.isEmpty() || it.name in only }
    listOf(false to "light", true to "dark").forEach { (dark, themeName) ->
        screens.forEach { screen ->
            // A fresh database per screen: a screen may change data (posting, skipping).
            val app = previewKoin(screen.today)
            runBlocking { seedPreviewData(app.koin, screen.today) }
            ImageComposeScene(width = (screen.width * scale).toInt(), height = (screen.height * scale).toInt(), density = Density(scale)) {
                PreviewFrame(app, dark) { screen.content(app) }
            }.use { scene ->
                var time = 0L
                repeat(SETTLE_FRAMES) {
                    scene.render(time)
                    time += FRAME_NANOS
                    Thread.sleep(FRAME_SLEEP_MILLIS)
                }
                val bytes = scene.render(time).encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
                File(dir, "${screen.name}-$themeName.png").writeBytes(bytes)
            }
            app.close()
        }
    }
    println("Snapshots: ${dir.absolutePath}")
}

private const val PREVIEW_CLOCK_START_MILLIS = 1_795_000_000_000L
private const val SETTLE_FRAMES = 40
private const val FRAME_NANOS = 50_000_000L
private const val FRAME_SLEEP_MILLIS = 25L
