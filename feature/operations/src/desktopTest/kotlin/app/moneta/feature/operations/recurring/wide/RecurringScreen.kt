package app.moneta.feature.operations.recurring.wide

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.common.TodaySource
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.operations.recurring.di.recurringModule
import java.util.Properties
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.koin.compose.KoinIsolatedContext
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/** The section of recurring rules offscreen, [width] dp wide, over a database in memory. */
@OptIn(InternalComposeUiApi::class, ExperimentalCoroutinesApi::class)
internal class RecurringScreen(
    private val width: Int = 1440,
    start: RecurringFormRoute? = null,
    prepare: suspend RecurringScreen.() -> Unit = {},
) : AutoCloseable {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@RecurringScreen.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }

    init {
        Dispatchers.setMain(UnconfinedTestDispatcher(dispatcher.scheduler))
    }

    private val application = koinApplication {
        modules(
            databaseModule(platform),
            ratesModule,
            recurringModule,
            module {
                single<TodaySource> { TodaySource { flowOf(LocalDate(2026, 12, 1)) } }
                single { UndoHistory() }
            },
        )
    }
    val koin = application.koin
    var closed = 0
        private set

    private var time = 0L
    private val back = DirectNavigationEventInput()
    private val navigation = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = NavigationEventDispatcher().also { it.addInput(back) }
    }
    private val models = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }
    private val life = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }.also { it.registry.currentState = Lifecycle.State.RESUMED }
    private val guard = MtLeaveGuard()

    init {
        run { prepare() }
    }

    private val scene = ImageComposeScene(width, 800, Density(1f), coroutineContext = dispatcher) {
        CompositionLocalProvider(
            LocalNavigationEventDispatcherOwner provides navigation,
            LocalViewModelStoreOwner provides models,
            LocalLifecycleOwner provides life,
            LocalLeaveGuard provides guard,
            LocalWindowLayout provides WindowLayout(width.dp, 800.dp),
        ) {
            KoinIsolatedContext(application) {
                MonetaTheme(darkTheme = false) {
                    RecurringSection(header = { actions -> Row { actions() } }, start = start, onStartClosed = { closed++ })
                }
            }
        }
    }

    init {
        frames(40)
    }

    /** Not `runTest`: the screen never lets it become idle. */
    fun <T> run(block: suspend () -> T): T {
        val job = CoroutineScope(dispatcher).async { block() }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
        return job.getCompleted()
    }

    fun frames(count: Int = 24) = repeat(count) {
        time += 16_000_000L
        dispatcher.scheduler.advanceTimeBy(16)
        dispatcher.scheduler.runCurrent()
        scene.render(time)
    }

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.strings(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    fun has(text: String): Boolean = nodes().any { text in it.strings() }

    fun hasStarting(text: String): Boolean = nodes().any { node -> node.strings().any { it.startsWith(text) } }

    fun click(text: String) {
        val node = checkNotNull(nodes().firstOrNull { text in it.strings() }) { "No «$text»: ${nodes().flatMap { it.strings() }}" }
        click(node.boundsInWindow.center)
    }

    /** The row of the table whose description starts with [title]. */
    fun clickRow(title: String) {
        val node = checkNotNull(nodes().firstOrNull { node -> node.strings().any { it.startsWith("$title, ") } }) { "No row «$title»" }
        click(node.boundsInWindow.center)
    }

    private fun click(at: Offset) {
        scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = time / 1_000_000)
        scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = time / 1_000_000, button = PointerButton.Primary)
        scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = time / 1_000_000, button = PointerButton.Primary)
        frames()
    }

    private fun field(description: String): SemanticsNode = checkNotNull(
        nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.EditableText) != null && description in it.strings() },
    ) { "No field «$description»: ${nodes().flatMap { it.strings() }}" }

    fun type(description: String, text: String) {
        field(description).config[SemanticsActions.SetText].action?.invoke(AnnotatedString(text))
        frames()
    }

    fun isFocused(description: String): Boolean = field(description).config.getOrNull(SemanticsProperties.Focused) == true

    fun press(key: Key) {
        val taken = scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
        if (key == Key.Escape && !taken) back.backCompleted()
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
        frames()
    }

    override fun close() {
        scene.close()
        models.viewModelStore.clear()
        application.close()
        Dispatchers.resetMain()
    }
}
