package app.moneta.core.designsystem.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes


@OptIn(ExperimentalFoundationApi::class)
internal class FormFieldHandle {
    val focus = FocusRequester()
    val view = BringIntoViewRequester()
}

/** Each failed save is a new instance, so the same field is scrolled to again. */
private class Failure(val field: String)

/**
 * The open [MtCardForm], as [MtLeaveGuard] sees it. The screen answers every `onSave` with [saved] or [failed];
 * until then «Сохранить» stays disabled.
 */
@Stable
class MtFormState : MtGuardedForm {
    internal var guard = MtLeaveGuard()
    internal var onSave: () -> Unit = {}
    internal var onClose: () -> Unit = {}

    /** Fields whose last keys the composition has not caught up with. */
    internal val touched = mutableSetOf<Any>()
    internal val isTouched: Boolean get() = touched.isNotEmpty()

    /** The change as the screen knows it. */
    internal var composedDirty = false
    override val dirty: Boolean get() = composedDirty || isTouched

    internal val fields = mutableMapOf<String, FormFieldHandle>()
    internal var lastField: String? = null
    private var failure by mutableStateOf<Failure?>(null)
    internal val failedField: Any? get() = failure
    internal val failedHandle: FormFieldHandle? get() = failure?.let { fields[it.field] }

    internal var asksInDialog = false

    /** `onSave` was called and is not answered yet. */
    val saving: Boolean get() = guard.saving

    /** The cursor goes back to the field it was in. */
    fun refocus() {
        (fields[lastField] ?: fields.values.firstOrNull())?.focus?.requestFocus()
    }

    override fun save() = onSave()

    override fun close() {
        touched.clear()
        onClose()
    }

    /** Saved. [show] shows the result, unless the user was leaving: then the form closes and the move goes on. */
    fun saved(show: () -> Unit = {}) {
        touched.clear()
        guard.saved(this, show)
    }

    /** Not saved. Scrolls to [field] (named by [formField]) and puts the cursor there. */
    fun failed(field: String? = null) {
        guard.failed(this)
        failure = field?.let(::Failure)
    }
}

@Composable
fun rememberMtFormState(): MtFormState = remember { MtFormState() }

/**
 * A field of the form, for [MtFormState.failed] and for coming back after the question. The [first] one takes the
 * cursor when the form opens — not under a finger, where that would raise the keyboard.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.formField(state: MtFormState, name: String, first: Boolean = false): Modifier {
    val handle = remember { FormFieldHandle() }
    DisposableEffect(state, name) {
        state.fields[name] = handle
        onDispose { if (state.fields[name] === handle) state.fields.remove(name) }
    }
    if (first && !LocalTouchInput.current) {
        LaunchedEffect(state) {
            withFrameNanos {}
            handle.focus.requestFocus()
        }
    }
    return bringIntoViewRequester(handle.view)
        .focusRequester(handle.focus)
        .onFocusChanged { if (it.hasFocus) state.lastField = name }
}

/**
 * A form in the card: header, scrolled [content], «Сохранить» and «Отмена» fixed at the bottom. Leaving it with
 * something typed ([dirty]) asks in the same place. Enter in a one-line field and Ctrl/Cmd+Enter anywhere save; Esc
 * closes an unchanged form, asks on a changed one and leaves the question. [idleActions] take the place of the buttons
 * until the first change. [headerActions] stand in the header before «×». [onClose] is called when the form is dropped
 * or left. With [asksInDialog] the leave question is the dialog of [MtLeaveQuestion], which has no «Сохранить».
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MtCardForm(
    title: String,
    dirty: Boolean,
    onSave: () -> Unit,
    onClose: () -> Unit,
    state: MtFormState = rememberMtFormState(),
    idleActions: (@Composable RowScope.() -> Unit)? = null,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    asksInDialog: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shell = LocalLeaveGuard.current
    val guard = shell ?: remember { MtLeaveGuard() }
    state.guard = guard
    state.composedDirty = dirty
    state.asksInDialog = asksInDialog
    SideEffect {
        state.onSave = onSave
        state.onClose = onClose
    }
    DisposableEffect(guard, state) {
        guard.attach(state)
        onDispose { guard.detach(state) }
    }
    val asking = guard.asksAbout(state)
    val idle = idleActions != null && !dirty
    val dismiss = {
        when {
            guard.asksAbout(state) -> guard.stay()
            // The move itself is nothing: once answered, the form closes before it.
            state.dirty -> guard.leave {}
            else -> guard.discard()
        }
    }
    NavigationBackHandler(state = rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = { dismiss() })

    val shortcuts = currentShortcuts()
    val focus = LocalFocusManager.current
    val keys = remember(guard, state, focus) { FormKeys(guard, state, focus) }
    keys.isTouch = LocalTouchInput.current
    DisposableEffect(keys) { onDispose { keys.leave() } }
    keys.idle = idle
    keys.dismiss = dismiss
    keys.passUndo = { shortcuts?.pass(UndoShortcut) }

    val question = remember { FocusRequester() }
    val asked = remember { booleanArrayOf(false) }
    LaunchedEffect(asking) {
        if (asking) {
            asked[0] = true
            if (asksInDialog) return@LaunchedEffect
            withFrameNanos {}
            question.requestFocus()
        } else if (asked[0]) {
            asked[0] = false
            withFrameNanos {}
            state.refocus()
        }
    }
    // After the effect above: the field at fault wins over the field left.
    LaunchedEffect(state.failedField) {
        val handle = state.failedHandle ?: return@LaunchedEffect
        withFrameNanos {}
        handle.view.bringIntoView()
        handle.focus.requestFocus()
    }

    val colors = MonetaTheme.colors
    CompositionLocalProvider(LocalFormKeys provides keys) {
        Column(
            Modifier
                .fillMaxSize()
                .onFocusChanged { keys.focusIn(it.hasFocus) }
                .onPreviewKeyEvent { event ->
                    if (!event.isEnter || !(event.isCtrlPressed || event.isMetaPressed)) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown) keys.save()
                    true
                }
                // Only what nothing below took: a button keeps its Enter, a multiline field its new line.
                .onKeyEvent { event ->
                    if (!event.isEnter || event.isAltPressed || event.isShiftPressed || (idle && !state.isTouched && !guard.asksAbout(state))) {
                        return@onKeyEvent false
                    }
                    if (event.type == KeyEventType.KeyDown) keys.save()
                    true
                },
        ) {
            MtCardHeader(title, onClose = { dismiss() }, actions = headerActions ?: {})
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp),
            ) { content() }
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))
            if (asking && asksInDialog) MtUnsavedDialog(onStay = guard::stay, onDiscard = guard::discard)
            if (asking && !asksInDialog) {
                CompositionLocalProvider(LocalFormKeys provides null) { Question(question, guard) }
            } else {
                val atEnd = LocalFormLabels.current == MtFormLabels.Start
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, if (atEnd) Alignment.End else Alignment.Start),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (idleActions != null && !dirty) {
                        idleActions()
                    } else {
                        val save = @Composable { WideButton("Сохранить", guard::save, keyHint = "Enter", enabled = !guard.saving) }
                        if (!atEnd) save()
                        WideButton("Отмена", guard::discard, style = WideButtonStyle.Text, keyHint = "Esc")
                        if (atEnd) save()
                    }
                }
            }
        }
    }
}

private val KeyEvent.isEnter: Boolean get() = key == Key.Enter || key == Key.NumPadEnter

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Question(focus: FocusRequester, guard: MtLeaveGuard) {
    var focused by remember { mutableStateOf(false) }
    val colors = MonetaTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .focusRequester(focus)
            .focusable()
            .border(2.dp, if (focused) colors.primary else colors.surfaceContainerLow, MtShapes.xs)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(Words.UNSAVED, style = MonetaTheme.typography.labelLarge.copy(fontSize = 13.sp), color = colors.onSurface)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Narrower than elsewhere: three of them in a row of a 324 card.
            WideButton("Сохранить", guard::save, padding = 11.dp)
            WideButton(Words.DISCARD, guard::discard, style = WideButtonStyle.Outlined, padding = 11.dp)
            WideButton(Words.STAY, guard::stay, style = WideButtonStyle.Text, padding = 11.dp)
        }
    }
}

/**
 * For an editor not built on [MtCardForm]: while composed it counts as an open form (letters and digits are silent),
 * and leaving it with something typed ([dirty]) asks in a dialog. «Не сохранять» calls [onDiscard] and then the waiting
 * move, so [onDiscard] only drops what was typed and does not navigate. While [writing] is true a move asks nothing and
 * waits for [MtLeaveGuard.written]; a failed write drops it with [MtLeaveGuard.stay]. Does nothing without a guard
 * above.
 */
@Composable
fun MtLeaveQuestion(dirty: Boolean, writing: () -> Boolean = { false }, onDiscard: () -> Unit) {
    val guard = LocalLeaveGuard.current ?: return
    val form = remember { OutsideForm() }
    form.dirty = dirty
    SideEffect {
        form.onDiscard = onDiscard
        form.isWriting = writing
    }
    DisposableEffect(guard, form) {
        guard.attach(form)
        onDispose { guard.detach(form) }
    }
    if (!guard.asksAbout(form)) return
    MtUnsavedDialog(onStay = guard::stay, onDiscard = guard::discard)
}

private class OutsideForm : MtGuardedForm {
    var onDiscard: () -> Unit = {}
    var isWriting: () -> Boolean = { false }
    override var dirty = false
    override val writing: Boolean get() = isWriting()

    /** There is no «Сохранить» in this question. */
    override fun save() = Unit

    override fun close() {
        // Now, not at the next composition: a move right after the answer must not ask again.
        dirty = false
        onDiscard()
    }
}
