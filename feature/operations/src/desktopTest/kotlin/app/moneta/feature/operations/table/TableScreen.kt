package app.moneta.feature.operations.table

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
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
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalTouchInput
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcutRoot
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.MtWindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.feature.operations.deletion.OperationDeletion
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.feed.FeedRoute
import app.moneta.feature.operations.feed.FeedStart
import kotlinx.coroutines.launch
import org.jetbrains.skia.Bitmap
import org.koin.compose.KoinIsolatedContext

/** The tests leave the clipboard of the machine alone. */
internal class FakeClipboard(private val held: String) : ClipboardManager {
    override fun getText(): AnnotatedString = AnnotatedString(held)

    override fun setText(annotatedString: AnnotatedString) = Unit
}

private object NoNavigator : Navigator {
    override fun navigateTo(route: Route) = Unit
    override fun navigateBack() = Unit
}

/** The section of [stand] offscreen, [width] dp wide (density 1), with what the shell gives it: the guard and the keys. */
private const val CARD = 296

@OptIn(InternalComposeUiApi::class)
internal class TableScreen(private val stand: TableStand, private val width: Int = 1440, height: Int = 800, start: FeedDetail? = null, touch: Boolean = false, clipboard: String = "") : AutoCloseable {
    val guard = MtLeaveGuard()
    private var time = 0L
    private var shown by mutableStateOf(true)
    private var window by mutableStateOf(width)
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

    private val scene = ImageComposeScene(width, height, Density(1f), coroutineContext = stand.dispatcher) {
        CompositionLocalProvider(
            LocalNavigationEventDispatcherOwner provides navigation,
            LocalViewModelStoreOwner provides models,
            LocalLifecycleOwner provides life,
            LocalLeaveGuard provides guard,
            LocalTouchInput provides touch,
            LocalClipboardManager provides FakeClipboard(clipboard),
        ) {
            KoinIsolatedContext(stand.application) {
                MonetaTheme(darkTheme = false) {
                    MtWindowLayout(Modifier.width(window.dp)) {
                        MtShortcutRoot {
                            Deletions()
                            ShellUndo()
                            if (shown) Box { FeedRoute(NoNavigator, FeedStart(detail = start)) }
                        }
                    }
                }
            }
        }
    }

    /** What the shell does with a deletion on a wide window. */
    @Composable
    private fun Deletions() {
        val deletion = stand.koin.get<OperationDeletion>()
        val pending by deletion.pending.collectAsState()
        LaunchedEffect(pending) {
            val id = pending ?: return@LaunchedEffect
            stand.undo.record("Операция удалена") { deletion.takeBack(id) }
            deletion.settle(id)
        }
    }

    /** The other keys the shell has heard. */
    val passed = mutableListOf<MtShortcut>()

    /** Ctrl/Cmd+Z the section has not taken. */
    @Composable
    private fun ShellUndo() {
        val scope = rememberCoroutineScope()
        MtShortcuts { shortcut ->
            (shortcut == MtShortcut(Key.Z, command = true)).also { if (it) scope.launch { stand.undo.undoLast() } else passed += shortcut }
        }
    }

    init {
        frames(40)
    }

    fun frames(count: Int = 24) = repeat(count) {
        time += 16_000_000L
        stand.dispatcher.scheduler.advanceTimeBy(16)
        stand.dispatcher.scheduler.runCurrent()
        scene.render(time)
    }

    private fun nodes(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.strings(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            listOfNotNull(config.getOrNull(SemanticsProperties.EditableText)?.text)

    fun texts(): List<String> = nodes().flatMap { it.strings() }

    fun has(text: String): Boolean = text in texts()

    fun hasPart(text: String): Boolean = texts().any { text in it }

    /** What the row says that has [part] in its description, or `null`. */
    fun row(part: String): String? = rowNode(part)?.config?.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()

    /** A row, unlike a button, is as wide as the table. */
    private fun rowNode(part: String): SemanticsNode? = nodes().firstOrNull { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { part in it && ", " in it } && node.size.height in 36..44 &&
            node.size.width > 500
    }

    fun markedRows(): Int = nodes().count { it.size.width > 500 && it.config.getOrNull(SemanticsProperties.Selected) == true }

    private fun fieldNode(description: String): SemanticsNode? = nodes().firstOrNull {
        it.config.getOrNull(SemanticsProperties.EditableText) != null &&
            it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(description) == true
    }

    /** The comment of the row the table begins with, of [comments]. */
    fun firstRow(comments: List<String>): String? = comments.filter { rowNode(it) != null }.minByOrNull { rowNode(it)!!.boundsInWindow.top }

    /** The height of the smallest button that says [text]. */
    fun buttonHeight(text: String): Float {
        var node: SemanticsNode? = nodes().last { text in it.strings() }
        while (node != null && node.config.getOrNull(SemanticsActions.OnClick) == null) node = node.parent
        return checkNotNull(node) { "«$text» is no button" }.boundsInWindow.height
    }

    fun wheel(ticks: Float) {
        scene.sendPointerEvent(PointerEventType.Scroll, Offset(minOf(600f, window / 2f), 400f), scrollDelta = Offset(0f, ticks), timeMillis = time / 1_000_000)
        frames(60)
    }

    /** The text of the open field, or `null`. */
    fun field(description: String): String? = fieldNode(description)?.config?.getOrNull(SemanticsProperties.EditableText)?.text

    /** As a screen reader does. */
    fun press(description: String) {
        checkNotNull(fieldNode(description)) { "No field «$description»" }.config[SemanticsActions.OnClick].action?.invoke()
        frames()
    }

    fun fieldBounds(description: String): Rect = checkNotNull(fieldNode(description)) { "No field «$description»" }.boundsInWindow

    /** The window becomes [width] dp wide, not wider than it was at first. */
    fun resize(width: Int) {
        window = width
        frames()
    }

    /** The user goes to another section. */
    fun leave() {
        shown = false
        frames()
    }

    fun comeBack() {
        shown = true
        frames()
    }

    fun bounds(text: String): Rect = checkNotNull(nodes().firstOrNull { text in it.strings() }) { "No «$text»: ${texts()}" }.boundsInWindow

    /** The cell of the row that has [part] in its description, under the header [column]. */
    fun cell(part: String, column: String): Offset {
        val row = checkNotNull(rowNode(part)) { "No row «$part»: ${texts()}" }.boundsInWindow
        val header = nodes().first { node -> node.strings().any { it.removeSuffix(" ↓").removeSuffix(" ↑") == column } }.boundsInWindow
        return Offset(header.center.x, row.center.y)
    }

    /** A click that leaves the focus where it is, as in a browser: on the last button that says [text]. */
    fun clickKeepingFocus(text: String) {
        var node: SemanticsNode? = nodes().last { text in it.strings() }
        while (node != null && node.config.getOrNull(SemanticsActions.OnClick) == null) node = node.parent
        checkNotNull(node) { "«$text» is no button" }.config[SemanticsActions.OnClick].action?.invoke()
        frames()
    }

    /** The same words may be on the card under the menu. */
    fun clickInMenu(text: String) = click(nodes().last { text in it.strings() }.boundsInWindow.center)

    /** The bar is under the table, and the same words stand in the form and the chips above: the lowest is its button. */
    fun clickInBar(text: String) {
        val table = bounds("Получатель").left
        click(nodes().filter { text in it.strings() && it.boundsInWindow.left >= table && it.boundsInWindow.right <= window - CARD }.maxBy { it.boundsInWindow.top }.boundsInWindow.center)
    }

    fun click(text: String) = click(bounds(text).center)

    /** The closed field of the entry line that says [text], under the header with the same words. */
    fun fieldBox(text: String): Offset = nodes().first { node ->
        text in node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() && node.config.getOrNull(SemanticsActions.OnClick) != null
    }.boundsInWindow.center

    fun click(
        at: Offset,
        button: PointerButton = PointerButton.Primary,
        meta: Boolean = false,
        ctrl: Boolean = false,
        shift: Boolean = false,
    ) {
        clickAtOnce(at, button, meta, ctrl, shift)
        frames(8)
    }

    /** Without a frame after it. */
    fun clickAtOnce(
        at: Offset,
        button: PointerButton = PointerButton.Primary,
        meta: Boolean = false,
        ctrl: Boolean = false,
        shift: Boolean = false,
    ) {
        val modifiers = PointerKeyboardModifiers(isMetaPressed = meta, isCtrlPressed = ctrl, isShiftPressed = shift)
        scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = time / 1_000_000)
        listOf(PointerEventType.Press, PointerEventType.Release).forEach { type ->
            scene.sendPointerEvent(
                type, at,
                timeMillis = time / 1_000_000,
                buttons = PointerButtons(
                    isPrimaryPressed = type == PointerEventType.Press && button == PointerButton.Primary,
                    isSecondaryPressed = type == PointerEventType.Press && button == PointerButton.Secondary,
                ),
                keyboardModifiers = modifiers,
                button = button,
            )
        }
    }

    /** By the time of the second click whatever the first one opened is on screen. */
    fun doubleClick(at: Offset) {
        click(at)
        click(at)
        frames()
    }

    /** A line of the card that says [text]: the table says it in the descriptions of its rows only. */
    fun cardLine(text: String): Offset = nodes().last { text in it.strings() }.boundsInWindow.center

    /** The current row of the table, by the bar at its left. */
    fun isCurrent(part: String): Boolean {
        val row = checkNotNull(rowNode(part)) { "No row «$part»" }.boundsInWindow
        val pixels = Bitmap().also { it.allocN32Pixels(width, 800) }
        scene.render(time).readPixels(pixels)
        return pixels.getColor(row.left.toInt() + 1, row.center.y.toInt()) != pixels.getColor(row.left.toInt() + 6, row.center.y.toInt())
    }

    fun longPress(at: Offset) {
        val touch = PointerType.Touch
        scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = time / 1_000_000, type = touch, buttons = PointerButtons(isPrimaryPressed = true))
        frames(60)
        scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = time / 1_000_000, type = touch, buttons = PointerButtons())
        frames()
    }

    fun press(key: Key, command: Boolean = false) {
        down(key, command)
        frames(8)
        up(key, command)
        frames()
    }

    /** The press alone, without a frame after it. An Esc nothing took is the system «back». */
    fun down(key: Key, command: Boolean = false) {
        val taken = scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, codePoint = if (key == Key.Seven) '7'.code else 0, isCtrlPressed = command))
        if (key == Key.Escape && !taken) back.backCompleted()
    }

    /** The comment of the operation the card shows, or `null`. */
    fun cardComment(): String? = field("Комментарий операции")

    fun up(key: Key, command: Boolean = false) {
        scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp, isCtrlPressed = command))
    }

    /** Replaces the text of the focused field: typed characters do not reach a field of an offscreen scene. */
    fun type(text: String) {
        val field = nodes().first {
            it.config.getOrNull(SemanticsProperties.Focused) == true && it.config.getOrNull(SemanticsActions.SetText) != null
        }
        field.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(text))
        frames()
    }

    /** As a keyboard types an amount. */
    fun keys(text: String) {
        text.forEach { char ->
            scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.KeyDown, codePoint = char.code))
            scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.KeyUp, codePoint = char.code))
            frames(4)
        }
        frames()
    }

    /** Whether something says the amount [typed], however its thousands are parted. */
    fun shows(typed: String): Boolean = texts().any { text -> text.filterNot { it.isWhitespace() || it == '\u2060' } == typed }

    /** Ctrl+V. */
    fun pasteClipboard() {
        down(Key.V, command = true)
        up(Key.V, command = true)
        frames()
    }

    override fun close() {
        scene.close()
        models.viewModelStore.clear()
    }
}
