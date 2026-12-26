package app.moneta.core.designsystem.table

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.EarlyKey
import app.moneta.core.designsystem.component.LINE_BREAKS
import app.moneta.core.designsystem.component.UndoShortcut
import app.moneta.core.designsystem.component.breaksBetween
import app.moneta.core.designsystem.component.edited
import app.moneta.core.designsystem.component.erased
import app.moneta.core.designsystem.component.hasBreaks
import app.moneta.core.designsystem.component.inOneLine
import app.moneta.core.designsystem.component.shortcutOf
import app.moneta.core.designsystem.component.typed
import app.moneta.core.designsystem.theme.MonetaTheme

/** The field opened by the table, provided around the editor of the column. */
internal class CellEditHost(
    val edit: CellEdit<*>,
    val finish: (CellMove, () -> Boolean) -> Unit,
    val cancel: () -> Unit,
    /** Whether the cell is still there and open to edits: a field removed with it writes nothing. */
    val alive: () -> Boolean,
    val returnFocus: () -> Unit,
    /** Closes an unchanged field and passes Ctrl/Cmd+Z on, as if pressed outside a field. */
    val undo: () -> Unit,
    /** The field can take keys now, those pressed before it first. */
    val ready: () -> Unit,
    /** A change made in the input: what the field shall show, `null` — the change is not for this field. */
    val hear: (TextFieldValue) -> TextFieldValue?,
)

internal val LocalCellEdit = staticCompositionLocalOf<CellEditHost?> { null }

/**
 * The field of a cell in edit, for `MtTableColumn.editor`. Enter (and the action key of an
 * on-screen keyboard) writes and goes down, Shift+Enter up, Tab and Shift+Tab
 * to the neighbour field, Esc cancels, a click elsewhere writes. [onCommit] is called only for a text the user has
 * changed; `false` keeps the field, with a red frame, and so does a paste of several lines or cells into an [end] field. Ctrl/Cmd+Z in a field showing the text it opened with
 * closes it and reaches [MtShortcuts]; with another text it stays the field's. A focused field leaving with the table writes too. [arrowsMove] — Up and Down write and move too.
 * [onText] follows the text of the field, from the one it opens with. [onCancel] is called before Esc closes the field,
 * however the key has reached it. [onRefused] tells the refused paste, and `null` once a change of the text has taken it
 * back.
 */
@Composable
fun MtCellField(
    initial: String,
    description: String,
    onCommit: (String) -> Boolean,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    end: Boolean = false,
    arrowsMove: Boolean = false,
    onText: (String) -> Unit = {},
    onCancel: () -> Unit = {},
    onRefused: (String?) -> Unit = {},
) {
    val host = LocalCellEdit.current ?: return
    val colors = MonetaTheme.colors
    val commit by rememberUpdatedState(onCommit)
    val opened = remember { initial }
    var value by remember {
        val typed = host.edit.typed
        mutableStateOf(
            if (typed.isEmpty()) {
                TextFieldValue(opened, TextRange(0, opened.length))
            } else {
                TextFieldValue(typed, TextRange(typed.length))
            },
        )
    }
    var rejected by remember { mutableStateOf(false) }
    val report by rememberUpdatedState(onText)
    LaunchedEffect(value.text) { report(value.text) }

    // Two amounts were pasted at once: the field keeps its text and is not left until the user has changed it.
    var refused by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }

    fun write(): Boolean {
        val accepted = !refused && (!host.edit.changed || value.text == opened || commit(value.text))
        rejected = !accepted
        return accepted
    }

    fun finish(move: CellMove) {
        host.finish(move, ::write)
    }
    val cancelled by rememberUpdatedState(onCancel)
    fun cancel() {
        cancelled()
        host.cancel()
    }
    val tellRefused by rememberUpdatedState(onRefused)
    fun change(next: TextFieldValue) {
        if (next.text != value.text) {
            rejected = false
            if (refused) tellRefused(null)
            refused = false
        }
        value = next
    }

    /** An untouched field is typed over whole. */
    fun over(): TextFieldValue = if (host.edit.touched) value else value.copy(selection = TextRange(0, value.text.length))

    fun press(next: TextFieldValue) {
        host.edit.touched = true
        host.edit.changed = true
        change(next)
    }

    fun insert(text: String) {
        val inserted = text.trim { it in LINE_BREAKS }
        when {
            inserted.isEmpty() -> Unit
            end && inserted.hasBreaks() -> {
                refused = true
                rejected = true
                tellRefused(inserted)
            }
            else -> press(over().typed(inserted.inOneLine()))
        }
    }

    val composed = value
    SideEffect {
        host.edit.input = composed
        host.edit.write = { write() }
        host.edit.shown = { value }
    }

    val style = cellTextStyle().copy(
        color = colors.onSurface,
        textAlign = if (end) TextAlign.End else TextAlign.Start,
        fontFeatureSettings = if (end) "tnum" else null,
    )
    BasicTextField(
        value,
        { next ->
            val pasted = breaksBetween(host.edit.input, next)
            if (pasted != null) {
                if (host.alive()) insert(pasted)
            } else {
                host.hear(next)?.let(::change)
            }
        },
        modifier
            .fillMaxWidth()
            .focusRequester(requester)
            .onFocusChanged {
                if (it.isFocused) {
                    host.edit.reached = true
                    host.edit.holdsFocus = true
                } else if (host.edit.holdsFocus && host.alive()) {
                    // Somebody else took the focus: it is not given back to the table. A field that is closing
                    // itself is not alive here.
                    host.edit.holdsFocus = false
                    host.finish(CellMove.None, ::write)
                }
            }
            .onPreviewKeyEvent { event ->
                if (shortcutOf(event) == UndoShortcut) {
                    if (value.text != opened) return@onPreviewKeyEvent false
                    host.undo()
                    return@onPreviewKeyEvent true
                }
                val move = when (event.key) {
                    Key.Enter, Key.NumPadEnter -> if (event.isShiftPressed) CellMove.Up else CellMove.Down
                    Key.Tab -> if (event.isShiftPressed) CellMove.Previous else CellMove.Next
                    Key.DirectionUp -> if (arrowsMove) CellMove.Up else return@onPreviewKeyEvent false
                    Key.DirectionDown -> if (arrowsMove) CellMove.Down else return@onPreviewKeyEvent false
                    Key.Escape -> null
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) {
                    if (move == null) cancel() else finish(move)
                }
                true
            }
            .semantics { contentDescription = description },
        textStyle = style,
        // The action key of an on-screen keyboard is its Enter: write and go down.
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { finish(CellMove.Down) }),
        singleLine = true,
        cursorBrush = SolidColor(colors.primary),
        decorationBox = { field ->
            val shape = RoundedCornerShape(6.dp)
            Box(
                Modifier.fillMaxSize()
                    .background(colors.surfaceContainerLowest, shape)
                    .border(2.dp, if (rejected) colors.error else colors.primary, shape)
                    .padding(horizontal = TableMetrics.FieldPadding),
                contentAlignment = Alignment.CenterStart,
            ) { Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { field() } }
        },
    )
    LaunchedEffect(Unit) {
        requester.requestFocus()
        host.edit.receive = { key ->
            when (key) {
                is EarlyKey.Text -> insert(key.text)
                EarlyKey.Backspace -> press(over().erased())
                is EarlyKey.Edit -> value.edited(key).let { if (it.text == value.text) change(it) else press(it) }.also { host.edit.touched = true }
                is EarlyKey.Enter -> finish(if (key.shift) CellMove.Up else CellMove.Down)
                is EarlyKey.Tab -> finish(if (key.shift) CellMove.Previous else CellMove.Next)
                EarlyKey.Up -> if (arrowsMove) finish(CellMove.Up)
                EarlyKey.Down -> if (arrowsMove) finish(CellMove.Down)
                EarlyKey.Escape -> cancel()
                EarlyKey.Undo -> if (value.text == opened) host.undo()
            }
        }
        host.ready()
    }
    DisposableEffect(Unit) {
        onDispose { if (host.edit.holdsFocus) host.returnFocus() }
    }
}
