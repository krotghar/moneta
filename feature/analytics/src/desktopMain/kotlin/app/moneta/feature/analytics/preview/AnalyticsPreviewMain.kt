package app.moneta.feature.analytics.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.AnalyticsState
import app.moneta.core.analytics.report.TopKind
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtWindowLayout
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.common.TodaySource
import app.moneta.core.navigation.AnalyticsAgeOfMoneyRoute
import app.moneta.core.navigation.AnalyticsCalendarRoute
import app.moneta.core.navigation.AnalyticsCapitalRoute
import app.moneta.core.navigation.AnalyticsCategoriesRoute
import app.moneta.core.navigation.AnalyticsCategoryRoute
import app.moneta.core.navigation.AnalyticsCompareRoute
import app.moneta.core.navigation.AnalyticsIncomeExpenseRoute
import app.moneta.core.navigation.AnalyticsOpsRoute
import app.moneta.core.navigation.AnalyticsPaceRoute
import app.moneta.core.navigation.AnalyticsPayeesRoute
import app.moneta.core.navigation.AnalyticsPlanFactRoute
import app.moneta.core.navigation.AnalyticsRecurringRoute
import app.moneta.core.navigation.AnalyticsReserveRoute
import app.moneta.core.navigation.AnalyticsReviewRoute
import app.moneta.core.navigation.AnalyticsRoute
import app.moneta.core.navigation.AnalyticsTopRoute
import app.moneta.core.navigation.AnalyticsTrendsRoute
import app.moneta.core.navigation.AnalyticsWhyRoute
import app.moneta.core.navigation.Route
import app.moneta.feature.analytics.di.analyticsFeatureModule
import app.moneta.feature.analytics.navigation.AnalyticsScreen
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.state.AnalyticsSession
import app.moneta.feature.analytics.ui.wide.CardItem
import app.moneta.feature.analytics.ui.wide.WideAnalytics
import app.moneta.feature.analytics.ui.wide.WideReport
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import org.jetbrains.skia.EncodedImageFormat
import org.koin.compose.KoinIsolatedContext
import org.koin.core.Koin
import org.koin.core.KoinApplication
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File
import java.util.Properties
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * The «Аналитика» tab on synthetic data in an in-memory database (the real `~/.moneta` is never touched):
 * `./gradlew :feature:analytics:run [--args="full|short|empty"]` — a window with a small back stack of the report
 * screens and a theme switch; `--args="snapshot <dir> [screen…]"` writes PNGs of every screen (or the named ones) in
 * both themes and the three histories; `--args="seed <file>"` writes the full synthetic history into a new database
 * file (to put into an emulator and try the gestures on real screens).
 */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "snapshot" -> return snapshot(File(args.getOrElse(1) { "build/analytics-preview" }), args.drop(2).toSet())
        "seed" -> return seedFile(File(args[1]))
    }
    val history = PreviewHistory.entries.firstOrNull { it.argument == args.firstOrNull() } ?: PreviewHistory.Full
    val app = previewKoin()
    runBlocking { seedPreviewData(app.koin, history) }
    application {
        val state = rememberWindowState(size = DpSize(400.dp, 860.dp))
        Window(onCloseRequest = ::exitApplication, title = "moneta. — аналитика (синтетика)", state = state) {
            var dark by remember { mutableStateOf(false) }
            val stack = remember { mutableStateListOf<Route>(AnalyticsRoute) }
            val nav = remember {
                ReportNav(
                    back = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
                    open = { route -> if (isAnalytics(route)) stack.add(route) else println("Preview: no screen for $route") },
                )
            }
            PreviewFrame(app, dark) {
                Box(Modifier.fillMaxSize()) {
                    // Widen the window for the wide layout.
                    MtWindowLayout { AnalyticsScreen(stack.last(), nav) }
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
                Surface(color = MonetaTheme.colors.surface) { content() }
            }
        }
    }
}

private fun isAnalytics(route: Route): Boolean = route::class.simpleName.orEmpty().startsWith("Analytics")

private fun seedFile(file: File) {
    require(!file.exists()) { "$file already exists" }
    val app = previewKoin(url = "jdbc:sqlite:${file.absolutePath}")
    runBlocking { seedPreviewData(app.koin, PreviewHistory.Full) }
    app.close()
    println("Seeded: ${file.absolutePath}")
}

internal fun previewKoin(url: String = JdbcSqliteDriver.IN_MEMORY): KoinApplication {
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
        private val millis = AtomicLong(PREVIEW_CLOCK_START_MILLIS)
        override fun now(): Instant = Instant.fromEpochMilliseconds(millis.getAndIncrement())
    }
    val fixed = module {
        single<TodaySource> { TodaySource { flowOf(PREVIEW_TODAY) } }
        single<Clock> { steppingClock }
    }
    return koinApplication { modules(databaseModule(platform), analyticsFeatureModule, fixed) }
}

/**
 * What the snapshot renders: name → route and window height (the summary is one long feed). A shot with a [window] width
 * is the place of the section in such a window, next to the side panel, with [report] and [card] open.
 */
private class Shot(
    val name: String,
    val route: Route,
    val height: Int = 844,
    val period: AnalyticsPeriod? = null,
    val window: Int? = null,
    val report: WideReport = WideReport.Overview,
    val card: CardItem? = null,
)

private val WINDOWS = mapOf(1024 to 768, 1280 to 800, 1440 to 900, 1920 to 1080)

/** Every report of the wide layout in every window; some with what a click opens. */
private fun wideShots(prefix: String, reports: List<WideReport>, windows: Collection<Int>, card: (WideReport) -> CardItem? = { null }): List<Shot> =
    windows.flatMap { window ->
        reports.map { Shot("wide-$prefix$window-${it.name.lowercase()}", AnalyticsRoute, WINDOWS.getValue(window), window = window, report = it, card = card(it)) }
    }

private fun shotsOf(history: PreviewHistory, ids: PreviewIds): List<Shot> {
    val october = AnalyticsPeriod.Month(YearMonth(2026, 10))
    val cafe = ids.cafe.value.toString()
    return when (history) {
        PreviewHistory.Full -> listOf(
            Shot("summary", AnalyticsRoute, 2200),
            Shot("pace", AnalyticsPaceRoute()),
            Shot("pace-envelope", AnalyticsPaceRoute(cafe)),
            Shot("trends", AnalyticsTrendsRoute),
            Shot("categories", AnalyticsCategoriesRoute),
            Shot("category", AnalyticsCategoryRoute(cafe), 1500),
            Shot("category-tag", AnalyticsCategoryRoute(cafe, ids.guests.value.toString())),
            Shot("why", AnalyticsWhyRoute(cafe)),
            Shot("ops-category", AnalyticsOpsRoute(categoryId = cafe)),
            Shot("ops-subcategory", AnalyticsOpsRoute(categoryId = ids.restaurants.value.toString(), includeSubcategories = false)),
            Shot("ops-day", AnalyticsOpsRoute(date = "2026-11-18")),
            Shot("compare", AnalyticsCompareRoute),
            Shot("months", AnalyticsIncomeExpenseRoute),
            Shot("capital", AnalyticsCapitalRoute),
            Shot("budget", AnalyticsPlanFactRoute),
            Shot("reserve", AnalyticsReserveRoute),
            Shot("age", AnalyticsAgeOfMoneyRoute),
            Shot("top", AnalyticsTopRoute),
            Shot("payees", AnalyticsPayeesRoute, 1500),
            Shot("calendar", AnalyticsCalendarRoute),
            Shot("subs", AnalyticsRecurringRoute),
            Shot("review", AnalyticsReviewRoute()),
            Shot("review-oct-0", AnalyticsReviewRoute(page = 0), period = october),
            Shot("review-oct-1", AnalyticsReviewRoute(page = 1), period = october),
            Shot("review-oct-2", AnalyticsReviewRoute(page = 2), period = october),
            Shot("review-oct-3", AnalyticsReviewRoute(page = 3), period = october),
            Shot("review-oct-4", AnalyticsReviewRoute(page = 4), period = october),
            Shot("review-year", AnalyticsReviewRoute(page = 0), period = AnalyticsPeriod.Year(2026)),
            Shot("review-year-4", AnalyticsReviewRoute(page = 4), period = AnalyticsPeriod.Year(2026)),
            Shot("review-year-2025", AnalyticsReviewRoute(), period = AnalyticsPeriod.Year(2025)),
        ) + wideShots("", WideReport.entries, listOf(1280, 1440, 1920)) +
            wideShots("card-", CardShots.keys.toList(), listOf(1024, 1280, 1440, 1920)) { CardShots.getValue(it)(ids) } +
            Shot("wide-1280-year-calendar", AnalyticsRoute, 800, AnalyticsPeriod.Year(2026), 1280, WideReport.Calendar) +
            Shot("wide-1280-year-review", AnalyticsRoute, 800, AnalyticsPeriod.Year(2026), 1280, WideReport.Review)
        PreviewHistory.Short -> listOf(
            Shot("summary-short", AnalyticsRoute, 2200),
            Shot("trends-short", AnalyticsTrendsRoute),
            Shot("compare-short", AnalyticsCompareRoute),
            Shot("reserve-short", AnalyticsReserveRoute),
            Shot("age-short", AnalyticsAgeOfMoneyRoute),
            Shot("subs-short", AnalyticsRecurringRoute),
            Shot("review-first", AnalyticsReviewRoute(), period = AnalyticsPeriod.Month(YearMonth(2026, 9))),
            Shot("review-year-short", AnalyticsReviewRoute(), period = AnalyticsPeriod.Year(2026)),
        ) + wideShots("short-", WideReport.entries, listOf(1280))
        PreviewHistory.Empty -> listOf(
            Shot("summary-empty", AnalyticsRoute),
            Shot("review-empty", AnalyticsReviewRoute()),
        ) + wideShots("empty-", listOf(WideReport.Overview), listOf(1280))
    }
}

/** What a click in the report opens. */
private val CardShots: Map<WideReport, (PreviewIds) -> CardItem> = mapOf(
    WideReport.Overview to { CardItem.Category(it.cafe) },
    WideReport.Categories to { CardItem.Category(it.restaurants, YearMonth(2026, 10)) },
    WideReport.Payees to { CardItem.Payee(it.city, TopKind.EXPENSES) },
    WideReport.Calendar to { CardItem.Day(LocalDate(2026, 11, 15)) },
)

private fun snapshot(dir: File, only: Set<String>) {
    dir.mkdirs()
    val scale = 2f
    val nav = ReportNav(back = {}, open = {})
    PreviewHistory.entries.forEach { history ->
        val app = previewKoin()
        val ids = runBlocking { seedPreviewData(app.koin, history) }
        warmUp(app.koin)
        listOf(false to "light", true to "dark").forEach { (dark, themeName) ->
            shotsOf(history, ids).filter { only.isEmpty() || it.name in only }.forEach { shot ->
                app.koin.get<AnalyticsSession>().setPeriod(shot.period ?: AnalyticsPeriod.Month(PREVIEW_TODAY.yearMonth))
                val window = shot.window?.let { WindowLayout(it.dp, shot.height.dp) }
                val width = window?.let { (it.width - checkNotNull(it.size).sidebarWidth).value.toInt() } ?: 390
                ImageComposeScene(width = (width * scale).toInt(), height = (shot.height * scale).toInt(), density = Density(scale)) {
                    PreviewFrame(app, dark) {
                        if (window != null) {
                            CompositionLocalProvider(LocalWindowLayout provides window) { WideAnalytics(nav, shot.report, shot.card) }
                        } else {
                            AnalyticsScreen(shot.route, nav)
                        }
                    }
                }.use { scene ->
                    var time = 0L
                    repeat(SETTLE_FRAMES) {
                        scene.render(time)
                        time += FRAME_NANOS
                        Thread.sleep(FRAME_SLEEP_MILLIS)
                    }
                    val bytes = scene.render(time).encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
                    File(dir, "${shot.name}-$themeName.png").writeBytes(bytes)
                }
            }
        }
        app.close()
    }
    println("Snapshots: ${dir.absolutePath}")
}

/** Builds the book once before the first frame, so screens are not snapshotted while still loading. */
private fun warmUp(koin: Koin) = runBlocking {
    withTimeout(30_000) { koin.get<AnalyticsSession>().book.first { it is AnalyticsState.Ready } }
}

private const val PREVIEW_CLOCK_START_MILLIS = 1_795_000_000_000L
private const val SETTLE_FRAMES = 40
private const val FRAME_NANOS = 50_000_000L
private const val FRAME_SLEEP_MILLIS = 25L
