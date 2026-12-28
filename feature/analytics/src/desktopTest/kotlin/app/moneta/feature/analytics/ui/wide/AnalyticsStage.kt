package app.moneta.feature.analytics.ui.wide

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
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
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalTouchInput
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtShortcutRoot
import app.moneta.core.designsystem.component.MtWindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.navigation.AnalyticsRoute
import app.moneta.core.navigation.Route
import app.moneta.feature.analytics.navigation.AnalyticsScreen
import app.moneta.feature.analytics.navigation.ReportNav
import org.koin.compose.KoinIsolatedContext
import org.koin.core.KoinApplication
import java.awt.Toolkit
import javax.swing.Timer

/** The section on synthetic data offscreen, [width] dp wide (density 1); a [route] other than the root is a phone screen. */
@OptIn(InternalComposeUiApi::class)
internal class AnalyticsStage(app: KoinApplication, width: Int = 1440, height: Int = 1000, route: Route = AnalyticsRoute) : AutoCloseable {
    val opened = mutableStateListOf<Route>()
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

    private val scene = ImageComposeScene(width, height, Density(1f)) {
        CompositionLocalProvider(
            LocalNavigationEventDispatcherOwner provides navigation,
            LocalViewModelStoreOwner provides models,
            LocalLifecycleOwner provides life,
            LocalLeaveGuard provides MtLeaveGuard(),
            LocalTouchInput provides false,
        ) {
            KoinIsolatedContext(app) {
                MonetaTheme(darkTheme = false) {
                    MtWindowLayout { MtShortcutRoot { AnalyticsScreen(route, ReportNav(back = {}, open = { opened += it })) } }
                }
            }
        }
    }

    private fun frames(count: Int) = repeat(count) {
        time += 16_000_000L
        scene.render(time)
        letSwingRun()
    }

    /** The reports are computed on other threads: frames until [condition] or five seconds. */
    fun await(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Not shown: $what. On screen: ${texts()}" }
            frames(1)
        }
        frames(4)
    }

    /** The view models live on the thread of Swing, and the test holds it: here it does what has come for it in 5 ms. */
    private fun letSwingRun() {
        val loop = Toolkit.getDefaultToolkit().systemEventQueue.createSecondaryLoop()
        Timer(5) { loop.exit() }.apply { isRepeats = false }.start()
        loop.enter()
    }

    fun awaitText(text: String) = await(text) { has(text) }

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.strings(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    fun texts(): List<String> = nodes().flatMap { it.strings() }.map(::plain)

    fun has(text: String): Boolean = texts().any { text in it }

    /** The first place where [text] is written, or the [last] one: a menu is over everything else. */
    fun click(text: String, last: Boolean = false) {
        val places = nodes().filter { node -> node.strings().any { plain(it) == text } }
        val node = (if (last) places.lastOrNull() else places.firstOrNull()) ?: error("No «$text» on screen: ${texts()}")
        val at = node.boundsInWindow.center
        point(PointerEventType.Move, at)
        point(PointerEventType.Press, at, pressed = true)
        point(PointerEventType.Release, at)
        frames(4)
    }

    private fun point(type: PointerEventType, at: Offset, pressed: Boolean = false) {
        scene.sendPointerEvent(type, at, buttons = PointerButtons(isPrimaryPressed = pressed), button = PointerButton.Primary.takeIf { type != PointerEventType.Move })
        frames(1)
    }

    fun press(key: Key, shift: Boolean = false) {
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, isShiftPressed = shift))
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp, isShiftPressed = shift))
        frames(4)
    }

    /** What the window does with Esc. */
    fun back() {
        back.backCompleted()
        frames(4)
    }

    /** Every amount of a thousand and more on the screen, as digits. */
    fun amounts(): Set<String> = texts().flatMap { Amount.findAll(it) }.map { match -> match.value.filter { it.isDigit() } }.toSet()

    override fun close() {
        scene.close()
        models.viewModelStore.clear()
    }
}

private val Amount = Regex("""\d{1,3}( \d{3})+""")

/** Without the special spaces of the money format. */
private fun plain(text: String): String = text.replace("\u2006\u2060", " ").replace('\u00A0', ' ')
