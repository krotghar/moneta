package app.moneta.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import app.moneta.core.designsystem.theme.MonetaTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher

/**
 * A scene of [width] × [height] dp (density 1) with what a window gives: the «back» dispatcher and a view model store.
 * Effects and `delay` run on virtual time.
 */
@OptIn(InternalComposeUiApi::class, ExperimentalCoroutinesApi::class)
internal class TestScreen(width: Int = 1000, height: Int = 600, content: @Composable () -> Unit) : AutoCloseable {
    val clock = StandardTestDispatcher()
    private var time = 0L
    private val back = DirectNavigationEventInput()
    private val navigation = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = NavigationEventDispatcher().also { it.addInput(back) }
    }
    private val models = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }
    private val scene = ImageComposeScene(width, height, Density(1f), coroutineContext = clock) {
        CompositionLocalProvider(
            LocalNavigationEventDispatcherOwner provides navigation,
            LocalViewModelStoreOwner provides models,
            LocalWindowLayout provides WindowLayout(width.dp, height.dp),
        ) {
            MonetaTheme(darkTheme = false) { content() }
        }
    }

    init {
        frames()
    }

    fun frames() = repeat(12) {
        time += 16_000_000L
        scene.render(time)
        clock.scheduler.runCurrent()
    }

    fun advance(millis: Long) {
        clock.scheduler.advanceTimeBy(millis)
        frames()
    }

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.says(text: String): Boolean =
        config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true ||
            config.getOrNull(SemanticsProperties.ContentDescription)?.contains(text) == true

    fun has(text: String): Boolean = nodes().any { it.says(text) }

    /** Of the first node that says [text]. */
    fun bounds(text: String): Rect = checkNotNull(nodes().firstOrNull { it.says(text) }) { "No «$text»" }.boundsInWindow

    fun count(text: String): Int = nodes().count { it.says(text) }

    /** The pixels of the frame that is [millis] after the last one. */
    fun picture(millis: Long = 16): ByteArray {
        time += millis * 1_000_000L
        return checkNotNull(scene.render(time).encodeToData()).bytes
    }

    fun click(text: String) {
        val node = checkNotNull(nodes().firstOrNull { it.says(text) }) { "No «$text»" }
        click(node.boundsInWindow.center.x, node.boundsInWindow.center.y)
    }

    fun click(x: Float, y: Float) {
        val at = Offset(x, y)
        scene.sendPointerEvent(PointerEventType.Move, at)
        scene.sendPointerEvent(PointerEventType.Press, at)
        scene.sendPointerEvent(PointerEventType.Release, at)
        frames()
    }

    fun move(x: Float, y: Float) {
        scene.sendPointerEvent(PointerEventType.Move, Offset(x, y))
        frames()
    }

    fun moveTo(text: String) {
        val at = checkNotNull(nodes().firstOrNull { it.says(text) }) { "No «$text»" }.boundsInWindow.center
        move(at.x, at.y)
    }

    /** [text] comes to the input of the field [description] with no key event. */
    fun insert(description: String, text: String) {
        val field = nodes().first { it.says(description) && it.config.getOrNull(SemanticsActions.InsertTextAtCursor) != null }
        field.config[SemanticsActions.InsertTextAtCursor].action?.invoke(AnnotatedString(text))
    }

    /** Gives the keyboard focus to the button that says [text], as Tab would. */
    fun focus(text: String) {
        var node: SemanticsNode? = checkNotNull(nodes().firstOrNull { it.says(text) }) { "No «$text»" }
        while (node != null && node.config.getOrNull(SemanticsActions.RequestFocus) == null) node = node.parent
        checkNotNull(node) { "«$text» takes no focus" }.config[SemanticsActions.RequestFocus].action?.invoke()
        frames()
    }

    fun type(char: Char, key: Key) {
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, codePoint = char.code))
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
        frames()
    }

    /** The press alone: what the web gives from a text field. An Esc nothing took is the system «back». */
    fun keyDown(key: Key, command: Boolean = false) {
        val taken = scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = command))
        if (key == Key.Escape && !taken) back.backCompleted()
        frames()
    }

    /** The press alone, without a frame after it. */
    fun keyDownAtOnce(key: Key, command: Boolean = false) {
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = command))
    }

    /** A key as the window gets it: the press and the release. */
    fun press(key: Key, command: Boolean = false) {
        keyDown(key, command)
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp, isCtrlPressed = command))
        frames()
    }

    override fun close() = scene.close()
}
