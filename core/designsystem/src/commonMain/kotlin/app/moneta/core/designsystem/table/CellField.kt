package app.moneta.core.designsystem.table

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.designsystem.component.EarlyKey
import app.moneta.core.designsystem.component.UndoShortcut
import app.moneta.core.designsystem.component.capturesPageKeys
import app.moneta.core.designsystem.component.earlyKeyOf
import app.moneta.core.designsystem.component.shortcutOf
import app.moneta.core.designsystem.theme.MonetaTheme
import kotlin.math.roundToInt

/** Where the field over the open cell is with the focus, and what it holds. */
internal class CellFocus {
    var focused = false

    /** A cell has opened and the field has not got the focus yet: what is typed is for the cell already. */
    var awaited = false

    /** The focus went away and the text was not accepted: the cell stays open, and the keys are not for it if somebody else has the focus. */
    var left = false

    /** What the field holds: the text it was last composed with, or its own change since. */
    var given = TextFieldValue()
        private set

    /** Every change of its own brings the field back to the text of the cell, taken or not. */
    var turn by mutableIntStateOf(0)
        private set

    fun hear(next: TextFieldValue) {
        given = next
        turn++
    }

    /** The opening whose text the field was last composed with. */
    var shownEdit: MtCellEdit? = null
        private set

    fun composed(open: OpenCell<*>) {
        given = open.value
        shownEdit = open.edit
    }
}

/** A key typed while the cell is open; `false` — a combination, not for a cell. */
internal fun <K : Any> MtTableState<K>.typed(event: KeyEvent): Boolean {
    if (shortcutOf(event) == UndoShortcut) {
        press(EarlyKey.Undo)
        return true
    }
    if (event.isCtrlPressed || event.isMetaPressed) return false
    if (event.key == Key.Escape) view.escapeTaken = true
    // The characters of a page come from the page.
    earlyKeyOf(event)?.takeUnless { capturesPageKeys && it is EarlyKey.Text }?.let(::press)
    return true
}

private val cursorKeys = setOf(Key.DirectionLeft, Key.DirectionRight, Key.MoveHome, Key.MoveEnd, Key.DirectionUp, Key.DirectionDown)

/** The keys the field does not hear of: they are the cell's. The rest it turns into a text itself. */
private fun <K : Any> MtTableState<K>.takes(event: KeyEvent): Boolean {
    val open = input.open ?: return false
    if (event.type != KeyEventType.KeyDown) return event.key == Key.Escape
    if (shortcutOf(event) == UndoShortcut) return typed(event)
    // Over words or to an end: the field places the cursor, and what is typed next goes there.
    if (event.key in cursorKeys && (event.isCtrlPressed || event.isMetaPressed || event.isAltPressed)) input.touch()
    if (event.isCtrlPressed || event.isMetaPressed) return false
    val key = earlyKeyOf(event)
    val own = when (key) {
        null, is EarlyKey.Text -> false
        EarlyKey.Up, EarlyKey.Down -> open.edit.arrowsMove
        // An input method edits the word it is composing itself.
        EarlyKey.Backspace, is EarlyKey.Edit -> open.value.composition == null
        else -> true
    }
    return own && typed(event)
}

/**
 * Shows the cell in edit, over the list: scrolling its row away does not drop it. One field goes from cell to cell with
 * the focus, so an on-screen keyboard stays as it is.
 */
@Composable
internal fun <T : Any, K : Any> CellField(state: MtTableState<K>, data: State<TableData<T, K>>, slots: List<ColumnSlot>, rowHeight: Dp) {
    val open = state.input.open ?: return
    val index = data.value.keys.indexOf(open.cell.key) ?: return
    val columnIndex = data.value.columns.indexOfFirst { it.key == open.cell.column }
    val column = data.value.columns.getOrNull(columnIndex) ?: return
    val slot = slots.getOrNull(columnIndex) ?: return
    val row = data.value.rows.getOrNull(index) ?: return
    val pad = TableMetrics.FieldPadding
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = { state.press(EarlyKey.Escape) })
    Box(
        Modifier
            .offset {
                val rect = state.cellRect(data.value.keys.indexOf(open.cell.key) ?: index, slot)
                val inset = (state.view.rowPx - (rowHeight - 8.dp).toPx()) / 2
                IntOffset((rect.left - pad.toPx()).roundToInt(), (rect.top + inset).roundToInt())
            }
            .size(with(LocalDensity.current) { slot.width.toDp() } + pad * 2, rowHeight - 8.dp)
            .onPreviewKeyEvent(state::takes)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (state.view.isExtraClick(down.uptimeMillis)) {
                        down.consume()
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    } else {
                        state.input.touch()
                    }
                }
            },
    ) {
        // A field whose cell is gone from the table goes away itself: nobody has taken the focus from it.
        CellText(state, open, onFocus = { if (it || data.value.canEdit(open.cell)) state.focused(it) })
        column.below?.invoke(row, open.value.text)
    }
}

@Composable
private fun <K : Any> CellText(state: MtTableState<K>, open: OpenCell<K>, onFocus: (Boolean) -> Unit) {
    val colors = MonetaTheme.colors
    val edit = open.edit
    val requester = remember { FocusRequester() }
    state.field.turn
    SideEffect { state.field.composed(open) }
    BasicTextField(
        open.value,
        state::hear,
        Modifier
            .fillMaxWidth()
            .focusRequester(requester)
            .onFocusChanged { onFocus(it.isFocused) }
            .semantics { contentDescription = edit.description },
        textStyle = cellTextStyle().copy(
            color = colors.onSurface,
            textAlign = if (edit.end) TextAlign.End else TextAlign.Start,
            fontFeatureSettings = if (edit.end) "tnum" else null,
        ),
        // The action key of an on-screen keyboard is its Enter: write and go down.
        keyboardOptions = KeyboardOptions(keyboardType = edit.keyboardType, imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { state.press(EarlyKey.Enter(shift = false)) }),
        singleLine = true,
        cursorBrush = SolidColor(colors.primary),
        decorationBox = { field ->
            val shape = RoundedCornerShape(6.dp)
            Box(
                Modifier.fillMaxSize()
                    .background(colors.surfaceContainerLowest, shape)
                    .border(2.dp, if (open.rejected) colors.error else colors.primary, shape)
                    .padding(horizontal = TableMetrics.FieldPadding),
                contentAlignment = Alignment.CenterStart,
            ) { Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { field() } }
        },
    )
    // The cell may have closed since: the focus is the table's again.
    LaunchedEffect(edit) { if (!state.field.focused && state.input.open != null) requester.requestFocus() }
}
