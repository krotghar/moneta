package app.moneta.feature.debts.preview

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
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.common.IdGenerator
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.debts.di.debtsModule
import app.moneta.feature.debts.list.DebtsScreen
import app.moneta.feature.debts.person.DebtPersonScreen
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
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
import kotlin.uuid.Uuid

/** A screen of the preview: shown in the `run` window by [name] and written by `snapshot`. */
internal class PreviewScreen(
    val name: String,
    val width: Int = 390,
    val height: Int = 844,
    /** The window counts as wide: `LocalWindowLayout` is its size, and the picture is the area beside the side panel. */
    val wide: Boolean = false,
    /** The database has no debts. */
    val empty: Boolean = false,
    val content: @Composable (PreviewIds?) -> Unit,
)

private val PreviewScreen.areaWidth: Int
    get() = if (wide) width - (WindowLayout(width.dp, height.dp).size?.sidebarWidth?.value?.toInt() ?: 0) else width

@Composable
private fun PreviewScreen.Show(ids: PreviewIds?) {
    if (wide) {
        CompositionLocalProvider(LocalWindowLayout provides WindowLayout(width.dp, height.dp)) { content(ids) }
    } else {
        content(ids)
    }
}

/** Navigation of the preview goes nowhere: the screens are looked at one by one. */
private object PreviewNavigator : Navigator {
    override fun navigateTo(route: Route) = println("Preview: navigate to $route")
    override fun navigateBack() = println("Preview: navigate back")
}

private fun person(name: String, id: (PreviewIds) -> PayeeId) = PreviewScreen(name) { ids ->
    DebtPersonScreen(PreviewNavigator, id(checkNotNull(ids)).value.toString())
}

private fun wideCard(name: String, width: Int, height: Int, id: (PreviewIds) -> PayeeId) =
    PreviewScreen("wide-$width-$name", width, height, wide = true) { ids ->
        DebtsScreen(PreviewNavigator, initialPerson = id(checkNotNull(ids)).value.toString())
    }

private fun allPreviews(): List<PreviewScreen> = listOf(
    PreviewScreen("debts-list") { _ -> DebtsScreen(PreviewNavigator) },
    PreviewScreen("debts-empty", empty = true) { _ -> DebtsScreen(PreviewNavigator) },
    person("person-owes-me") { it.owesMe },
    person("person-i-owe") { it.iOwe },
    person("person-two-currencies") { it.twoCurrencies },
    person("person-settled") { it.settled },
) + listOf(1280, 1440, 1920).flatMap { width -> widePreviews(width, if (width == 1920) 1080 else 800) }

private fun widePreviews(width: Int, height: Int): List<PreviewScreen> = listOf(
    PreviewScreen("wide-$width-list", width, height, wide = true) { _ -> DebtsScreen(PreviewNavigator) },
    PreviewScreen("wide-$width-empty", width, height, wide = true, empty = true) { _ -> DebtsScreen(PreviewNavigator) },
    wideCard("owes-me", width, height) { it.owesMe },
    wideCard("i-owe", width, height) { it.iOwe },
    wideCard("two-currencies", width, height) { it.twoCurrencies },
    wideCard("settled", width, height) { it.settled },
)

/**
 * The «Долги» screens on synthetic data in an in-memory database (the real `~/.moneta` is never touched):
 * `./gradlew :feature:debts:run [--args="<screen>"]` — a window with a theme switch;
 * `--args="snapshot <dir> [light|dark] [screen…]"` writes PNGs of every screen (or the named ones) in both themes or in
 * the named one. The dark theme goes in a separate JVM run.
 */
fun main(args: Array<String>) {
    if (args.firstOrNull() == "snapshot") {
        val rest = args.drop(2)
        val themes = rest.filter { it == "light" || it == "dark" }.toSet()
        return snapshot(File(args.getOrElse(1) { "build/debts-preview" }), themes, rest.filterNot { it == "light" || it == "dark" }.toSet())
    }
    val screen = allPreviews().firstOrNull { it.name == args.firstOrNull() } ?: allPreviews().first()
    val app = previewKoin()
    val ids = app.seed(screen)
    application {
        val state = rememberWindowState(size = DpSize((screen.width + 10).dp, (screen.height + 16).coerceAtMost(900).dp))
        Window(onCloseRequest = ::exitApplication, title = "moneta. — долги (синтетика)", state = state) {
            var dark by remember { mutableStateOf(false) }
            PreviewFrame(app, dark) {
                Box(Modifier.fillMaxSize()) {
                    screen.Show(ids)
                    Switch(checked = dark, onCheckedChange = { dark = it }, modifier = Modifier.align(Alignment.TopEnd))
                }
            }
        }
    }
}

private fun KoinApplication.seed(screen: PreviewScreen): PreviewIds? = runBlocking {
    if (screen.empty) {
        koin.get<SettingsRepository>().setMainCurrency(CurrencyCode("AMD"))
        null
    } else {
        seedPreviewData(koin, PREVIEW_TODAY)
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

private fun previewKoin(): KoinApplication {
    val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = Dispatchers.IO
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    // «Today», the clock and the ids are fixed: the colour of a person's avatar comes from the id.
    val steppingClock = object : Clock {
        private val millis = AtomicLong(PREVIEW_CLOCK_START_MILLIS)
        override fun now(): Instant = Instant.fromEpochMilliseconds(millis.getAndIncrement())
    }
    val ids = AtomicLong()
    val fixed = module {
        single<TodaySource> { TodaySource { flowOf(PREVIEW_TODAY) } }
        single<Clock> { steppingClock }
        single<IdGenerator> { IdGenerator { Uuid.fromLongs(PREVIEW_ID_PREFIX, ids.incrementAndGet()) } }
        single { UndoHistory() }
    }
    return koinApplication { modules(databaseModule(platform), ratesModule, debtsModule, fixed) }
}

private fun snapshot(dir: File, themes: Set<String>, only: Set<String>) {
    dir.mkdirs()
    val scale = 2f
    val screens = allPreviews().filter { only.isEmpty() || it.name in only }
    listOf(false to "light", true to "dark").filter { themes.isEmpty() || it.second in themes }.forEach { (dark, themeName) ->
        screens.forEach { screen ->
            val app = previewKoin()
            val ids = app.seed(screen)
            ImageComposeScene(width = (screen.areaWidth * scale).toInt(), height = (screen.height * scale).toInt(), density = Density(scale)) {
                PreviewFrame(app, dark) { screen.Show(ids) }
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

private const val PREVIEW_ID_PREFIX = 0x0192_0000_0000_7000L
private const val PREVIEW_CLOCK_START_MILLIS = 1_795_000_000_000L
private const val SETTLE_FRAMES = 40
private const val FRAME_NANOS = 50_000_000L
private const val FRAME_SLEEP_MILLIS = 25L
