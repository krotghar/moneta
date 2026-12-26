package app.moneta.core.designsystem.table

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.component.EarlyKey
import app.moneta.core.designsystem.component.capturesPageKeys
import app.moneta.core.designsystem.component.UndoShortcut
import app.moneta.core.designsystem.component.earlyKeyOf
import app.moneta.core.designsystem.component.rememberShortcutPass
import app.moneta.core.designsystem.component.shortcutOf
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

internal object TableMetrics {
    val Gap = 12.dp
    val Start = 8.dp
    val End = 18.dp
    val Header = 30.dp
    val Scrollbar = 10.dp
    val FieldPadding = 7.dp
    const val HINT_DELAY = 600L
}

/** What the handlers of the table read: always the latest, however long ago they were set up. */
private class TableData<T : Any, K : Any>(
    val rows: List<T>,
    val keys: TableRows<K>,
    val columns: List<MtTableColumn<T>>,
    val kind: (T) -> MtRowKind,
    val onHit: (MtTableHit<K>) -> Unit,
    val onKey: (KeyEvent) -> Boolean,
    val apple: Boolean,
) {
    fun canEdit(row: Int, column: Int): Boolean {
        val spec = columns.getOrNull(column) ?: return false
        val item = rows.getOrNull(row) ?: return false
        return spec.editor != null && spec.editable(item)
    }

    fun canEdit(cell: MtCell<K>): Boolean {
        val row = keys.indexOf(cell.key) ?: return false
        return canEdit(row, columns.indexOfFirst { it.key == cell.column })
    }
}

/** The pointer over the table. Read by the drawing and the tooltip only. */
private class Pointer {
    var position by mutableStateOf<Offset?>(null)
    var presses by mutableIntStateOf(0)
}

/**
 * A table of thousands of rows, all [rowHeight] high (44 dp under a finger). Rows are drawn, not composed: only the cell
 * in edit is a component. Arrows, Home, End, Page keys, Space, Ctrl/Cmd+A and Esc (with rows marked or a field open) are
 * the table's own, the rest goes to [onKey] and then further. [onCurrent] follows the cursor, [onHit] the pointer.
 * Sorting is the caller's: a click on a sortable header only asks by [onSort].
 */
@Composable
fun <T : Any, K : Any> MtTable(
    rows: List<T>,
    key: (T) -> K,
    columns: List<MtTableColumn<T>>,
    state: MtTableState<K>,
    rowDescription: (T) -> String,
    modifier: Modifier = Modifier,
    kind: (T) -> MtRowKind = { MtRowKind.Row },
    onCurrent: (K) -> Unit = {},
    onHit: (MtTableHit<K>) -> Unit = {},
    onKey: (KeyEvent) -> Boolean = { false },
    rowHeight: Dp = 36.dp,
    sort: MtSort? = null,
    onSort: (MtSort) -> Unit = {},
) {
    val colors = MonetaTheme.colors
    val density = LocalDensity.current
    val height = denseHeight(rowHeight)
    val apple = LocalApplePlatform.current
    val currentKey by rememberUpdatedState(key)
    val currentKind by rememberUpdatedState(kind)
    val keys = remember(rows) {
        TableRows(rows.size, { currentKey(rows[it]) }, { currentKind(rows[it]) == MtRowKind.Row })
    }
    val latest = TableData(rows, keys, columns, kind, onHit, onKey, apple)
    val data = rememberUpdatedState(latest)
    val current by rememberUpdatedState(onCurrent)
    val pointer = remember { Pointer() }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val total = constraints.maxWidth
        val slots = remember(columns, total, density) {
            with(density) {
                columnSlots(
                    total.toFloat(),
                    columns.map { ColumnSpec(it.min.toPx(), it.weight, rigid = it.checkColor != null) },
                    TableMetrics.Gap.toPx(), TableMetrics.Start.toPx(), TableMetrics.End.toPx(),
                )
            }
        }
        val painter = rememberCellPainter(total)
        SideEffect {
            val view = state.view
            view.rows = keys
            view.columns = columns.map { it.key }
            view.editable = columns.indices.filter { columns[it].editor != null }
            view.editableCell = latest::canEdit
            view.slots = slots
            view.rowPx = with(density) { height.roundToPx().toFloat() }
            view.gap = with(density) { TableMetrics.Gap.toPx() }
            view.onCurrent = { current(it) }
        }
        FollowRows(state, latest)
        Column {
            TableHeader(rows.size, keys, columns, slots, state, sort, onSort)
            val scrollbarPx = if (platformHasScrollbar) with(density) { TableMetrics.Scrollbar.toPx() } else 0f
            Box(
                Modifier.fillMaxSize()
                    .clipToBounds()
                    .onGloballyPositioned { state.view.origin = it.positionInWindow() }
                    .focusRequester(state.focusRequester)
                    .onKeyEvent { event ->
                        if (event.key == Key.Escape && event.type == KeyEventType.KeyUp && state.view.escapeTaken) {
                            state.view.escapeTaken = false
                            return@onKeyEvent true
                        }
                        val taken = tableKey(state, data.value, event)
                        if (event.key == Key.Escape && event.type == KeyEventType.KeyDown) state.view.escapeTaken = taken
                        // What is typed in a focused field bubbles up here: it is not for the caller.
                        taken || (state.session?.holdsFocus != true && data.value.onKey(event))
                    }
                    .focusable()
                    .hover(pointer)
                    .gestures(state, data, scrollbarPx),
            ) {
                // Everything that follows the cursor is under the list: moving redraws this layer alone.
                Box(
                    Modifier.fillMaxSize().graphicsLayer().drawBehind {
                        drawRowStates(state, data.value, pointer, painter, slots, colors.run {
                            StateColors(secondaryContainer, surfaceContainerLow, primary, surfaceContainerLowest, outlineVariant)
                        })
                    },
                )
                LazyColumn(state = state.list, modifier = Modifier.fillMaxSize()) {
                    // Keys of a lazy list have to be saveable on Android, a value class is not.
                    items(count = rows.size, key = { keys.keyAt(it).toString() }, contentType = { 0 }) { index ->
                        val row = rows.getOrNull(index) ?: return@items
                        TableRow(row, key(row), height, columns, slots, painter, state, kind(row), rowDescription(row), data)
                    }
                }
                CellEditor(state, data, slots, height)
                CellHint(state, data, pointer, slots)
                TableScrollbar(state.list, Modifier.align(Alignment.CenterEnd))
            }
        }
        // Last: effects leave in reverse order, so a field leaving with the table finds it already detached.
        DisposableEffect(state) {
            state.view.attached = true
            onDispose {
                state.view.attached = false
                state.leave()
            }
        }
    }
}

/** Effects that run after the composition: a field whose row is gone is dropped here, not while composing. */
@Composable
private fun <T : Any, K : Any> FollowRows(state: MtTableState<K>, data: TableData<T, K>) {
    val editing = state.editing
    val canEdit = editing != null && data.canEdit(editing)
    LaunchedEffect(data.keys, data.columns, editing, canEdit) { state.rowsChanged() }
    // The field is shown when it opens (the commit before a move may have reordered the rows) and stays in view when
    // the table gets lower, as under a keyboard.
    LaunchedEffect(state.session) {
        val cell = state.editing ?: return@LaunchedEffect
        var height = Int.MAX_VALUE
        snapshotFlow { state.list.layoutInfo.viewportSize.height }.collect {
            if (it < height) state.reveal(cell.key)
            height = it
        }
    }
}

@Composable
private fun <T : Any, K : Any> TableRow(
    row: T,
    rowKey: K,
    height: Dp,
    columns: List<MtTableColumn<T>>,
    slots: List<ColumnSlot>,
    painter: CellPainter,
    state: MtTableState<K>,
    kind: MtRowKind,
    description: String,
    data: State<TableData<T, K>>,
) {
    val marked by remember(state, rowKey) { derivedStateOf { rowKey in state.marked } }
    val isMarked = marked
    val hairline = MonetaTheme.colors.surfaceContainerHighest

    fun hit(gesture: MtTableGesture) {
        val rows = data.value.keys
        val index = rows.indexOf(rowKey) ?: return
        val column = columns.indexOfFirst { it.checkColor == null }
        val slot = slots.getOrNull(column) ?: return
        state.select(if (gesture == MtTableGesture.Menu) state.selection.menu(rows, rowKey) else state.selection.focus(rows, rowKey))
        val cell = state.cellRect(index, slot).translate(state.view.origin)
        data.value.onHit(MtTableHit(gesture, rowKey, columns[column].key, cell, cell.center, shift = false, command = false))
    }

    Box(
        Modifier.fillMaxWidth()
            .height(height)
            .semantics {
                contentDescription = description
                selected = isMarked
                onClick {
                    hit(MtTableGesture.Click)
                    true
                }
                onLongClick {
                    hit(MtTableGesture.Menu)
                    true
                }
                customActions = listOf(
                    CustomAccessibilityAction("Меню") {
                        hit(MtTableGesture.Menu)
                        true
                    },
                )
            }
            .drawBehind {
                drawRect(hairline, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
                val editing = state.editing?.takeIf { it.key == rowKey }?.column
                for (i in columns.indices) {
                    val column = columns[i]
                    val slot = slots.getOrNull(i) ?: continue
                    if (column.checkColor != null || column.key == editing) continue
                    column.draw(painter.cell(this, slot, column.end, kind == MtRowKind.Group), row)
                }
            },
    )
}

private class StateColors(val marked: Color, val hovered: Color, val current: Color, val frame: Color, val frameBorder: Color)

/** Marks, the hovered row, the current one, check boxes and the frame of the hovered cell. */
private fun <T : Any, K : Any> DrawScope.drawRowStates(
    state: MtTableState<K>,
    data: TableData<T, K>,
    pointer: Pointer,
    painter: CellPainter,
    slots: List<ColumnSlot>,
    colors: StateColors,
) {
    val rowPx = state.view.rowPx
    if (rowPx <= 1f) return
    val at = pointer.position
    val scroll = state.scrollPx()
    val hovered = at?.let { state.rowAt(it.y) }
    val selection = state.selection
    var index = (scroll / rowPx).toInt().coerceAtLeast(0)
    while (index < data.rows.size && index * rowPx - scroll < size.height) {
        val top = index * rowPx - scroll
        val row = data.rows.getOrNull(index) ?: break
        val key = data.keys.keyAt(index) ?: break
        val marked = key in selection.marked
        if (marked || index == hovered) {
            drawRect(if (marked) colors.marked else colors.hovered, Offset(0f, top), Size(size.width, rowPx))
        }
        if (key == selection.current) drawRect(colors.current, Offset(0f, top), Size(3.dp.toPx(), rowPx))
        for (i in data.columns.indices) {
            val column = data.columns[i]
            val slot = slots.getOrNull(i) ?: continue
            val check = column.checkColor
            if (check != null) {
                if (data.keys.markable(index) && (index == hovered || selection.marked.isNotEmpty())) {
                    val side = 18.dp.toPx()
                    painter.icon(
                        this,
                        if (marked) "check_box" else "check_box_outline_blank",
                        Offset(slot.x + (slot.width - side) / 2, top + (rowPx - side) / 2),
                        side,
                        if (marked) check else painter.outline,
                    )
                }
            } else if (index == hovered && column.framed?.invoke(row) == true &&
                columnAt(slots, at.x, state.view.gap) == i
            ) {
                val pad = 6.dp.toPx()
                val box = 28.dp.toPx()
                val topLeft = Offset(slot.x - pad, top + (rowPx - box) / 2)
                val frame = Size(slot.width + 2 * pad, box)
                val radius = CornerRadius(6.dp.toPx())
                drawRoundRect(colors.frame, topLeft, frame, radius)
                drawRoundRect(colors.frameBorder, topLeft, frame, radius, Stroke(1.dp.toPx()))
            }
        }
        index++
    }
}

@Composable
private fun <T : Any, K : Any> TableHeader(
    rowCount: Int,
    keys: TableRows<K>,
    columns: List<MtTableColumn<T>>,
    slots: List<ColumnSlot>,
    state: MtTableState<K>,
    sort: MtSort?,
    onSort: (MtSort) -> Unit,
) {
    val colors = MonetaTheme.colors
    val style = MonetaTheme.typography.bodySmall
    val markable = remember(keys) { derivedStateOf { (0 until rowCount).count { keys.markable(it) } } }
    Layout(
        content = {
            columns.forEach { column ->
                val check = column.checkColor
                if (check != null) {
                    val all by remember(state, markable) {
                        derivedStateOf { state.marked.isNotEmpty() && state.marked.size == markable.value }
                    }
                    Box(
                        Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Отметить все") {
                            if (all) state.clearMarks() else state.select(state.selection.markAll(keys))
                            state.focus()
                        }.semantics { contentDescription = "Отметить все" },
                        contentAlignment = Alignment.Center,
                    ) {
                        MtIcon(
                            if (all) "check_box" else "check_box_outline_blank",
                            size = 18.dp,
                            tint = if (all) check else colors.outline,
                        )
                    }
                } else {
                    val sorted = sort?.takeIf { it.column == column.key }
                    val click = if (column.sortable) {
                        Modifier.clickable(onClickLabel = "Сортировать") {
                            onSort(MtSort(column.key, sorted?.descending != true))
                        }
                    } else {
                        Modifier
                    }
                    Box(click, contentAlignment = if (column.end) Alignment.CenterEnd else Alignment.CenterStart) {
                        val arrow = when {
                            sorted == null -> ""
                            sorted.descending -> " ↓"
                            else -> " ↑"
                        }
                        Text(
                            withCurrencyGlyphs(column.title + arrow),
                            style = style,
                            color = if (sorted == null) colors.onSurfaceVariant else colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        modifier = Modifier.fillMaxWidth().height(TableMetrics.Header).drawBehind {
            drawRect(colors.outlineVariant, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
        },
    ) { measurables, constraints ->
        val placeables = measurables.mapIndexed { i, m ->
            val width = slots.getOrNull(i)?.width?.roundToInt() ?: 0
            m.measure(Constraints.fixed(width, constraints.maxHeight))
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { i, p -> p.place(slots.getOrNull(i)?.x?.roundToInt() ?: 0, 0) }
        }
    }
}

/** The field of the cell in edit, over the list: scrolling its row away does not drop it. */
@Composable
private fun <T : Any, K : Any> CellEditor(
    state: MtTableState<K>,
    data: State<TableData<T, K>>,
    slots: List<ColumnSlot>,
    rowHeight: Dp,
) {
    val edit = state.session ?: return
    val index = data.value.keys.indexOf(edit.cell.key) ?: return
    val columnIndex = data.value.columns.indexOfFirst { it.key == edit.cell.column }
    val column = data.value.columns.getOrNull(columnIndex) ?: return
    val editor = column.editor ?: return
    val slot = slots.getOrNull(columnIndex) ?: return
    val row = data.value.rows.getOrNull(index) ?: return
    if (!column.editable(row)) return
    val density = LocalDensity.current
    val pad = TableMetrics.FieldPadding
    val pass = rememberShortcutPass()
    key(edit) {
        val host = remember {
            CellEditHost(
                edit = edit,
                finish = { move, commit -> state.finish(edit, move, commit) },
                cancel = {
                    if (state.session === edit) {
                        state.view.escapeTaken = true
                        state.closeEditor()
                    }
                },
                alive = { state.session === edit && data.value.canEdit(edit.cell) },
                returnFocus = { state.focus() },
                undo = {
                    // Presses that wait behind this one have no field to wait for.
                    val presses = 1 + edit.early.count { it == EarlyKey.Undo }
                    edit.early.clear()
                    // Now, not when the field is gone: what is pressed next is the table's.
                    edit.holdsFocus = false
                    if (state.session === edit) state.closeEditor()
                    state.focus()
                    repeat(presses) { pass(UndoShortcut) }
                },
                ready = { state.deliver(edit) },
                hear = { state.hear(edit, it) },
            )
        }
        Box(
            Modifier
                .offset {
                    val rect = state.cellRect(data.value.keys.indexOf(edit.cell.key) ?: index, slot)
                    val inset = (state.view.rowPx - (rowHeight - 8.dp).toPx()) / 2
                    IntOffset((rect.left - pad.toPx()).roundToInt(), (rect.top + inset).roundToInt())
                }
                .size(with(density) { slot.width.toDp() } + pad * 2, rowHeight - 8.dp)
                // Until the next frame the closed field still has the focus: its keys are for the one that opens.
                .onPreviewKeyEvent { event ->
                    if (state.session === edit) {
                        if (event.key in cursorKeys) edit.touched = true
                        return@onPreviewKeyEvent false
                    }
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                    if (event.key == Key.Escape) state.view.escapeTaken = true
                    // The last field of the move: there is no next one to keep the combination for.
                    if (state.session == null && shortcutOf(event) == UndoShortcut) {
                        host.undo()
                        return@onPreviewKeyEvent true
                    }
                    bufferKey(state, event)
                }
                .pointerInput(edit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        if (state.view.isExtraClick(down.uptimeMillis)) {
                            down.consume()
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                event.changes.forEach { it.consume() }
                            } while (event.changes.any { it.pressed })
                        } else {
                            edit.touched = true
                        }
                    }
                },
        ) {
            CompositionLocalProvider(LocalCellEdit provides host) { editor(row) }
        }
    }
}

private data class HintTarget(val row: Int, val column: Int, val scroll: Float, val presses: Int)

private data class Hint(val text: String, val at: IntOffset)

@Composable
private fun <T : Any, K : Any> CellHint(
    state: MtTableState<K>,
    data: State<TableData<T, K>>,
    pointer: Pointer,
    slots: List<ColumnSlot>,
) {
    var hint by remember { mutableStateOf<Hint?>(null) }
    LaunchedEffect(state, slots) {
        var pressedAt = pointer.presses
        snapshotFlow {
            val at = pointer.position
            val row = at?.let { state.rowAt(it.y) }
            if (at == null || row == null) {
                null
            } else {
                HintTarget(row, columnAt(slots, at.x, state.view.gap), state.scrollPx(), pointer.presses)
            }
        }.collectLatest { target ->
            hint = null
            if (target == null) return@collectLatest
            // A press hides the hint until the pointer moves to another cell.
            if (target.presses != pressedAt) {
                pressedAt = target.presses
                return@collectLatest
            }
            val row = data.value.rows.getOrNull(target.row) ?: return@collectLatest
            val text = data.value.columns.getOrNull(target.column)?.hint?.invoke(row) ?: return@collectLatest
            val slot = slots.getOrNull(target.column) ?: return@collectLatest
            delay(TableMetrics.HINT_DELAY)
            val cell = state.cellRect(target.row, slot)
            hint = Hint(text, IntOffset(cell.left.roundToInt(), cell.bottom.roundToInt()))
        }
    }
    val shown = hint ?: return
    val colors = MonetaTheme.colors
    Popup(offset = shown.at) {
        Text(
            withCurrencyGlyphs(shown.text),
            Modifier.widthIn(max = 360.dp)
                .background(colors.inverseSurface, RoundedCornerShape(7.dp))
                .padding(horizontal = 9.dp, vertical = 4.dp),
            style = MonetaTheme.typography.bodySmall,
            color = colors.inverseOnSurface,
        )
    }
}

private fun Modifier.hover(pointer: Pointer): Modifier = pointerInput(pointer) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull() ?: continue
            if (event.type == PointerEventType.Press) pointer.presses++
            pointer.position = when {
                event.type == PointerEventType.Exit || change.type != PointerType.Mouse -> null
                else -> change.position
            }
        }
    }
}

private class LastClick(val key: Any, val column: Int, val time: Long)

private class Target<K : Any>(val row: Int, val key: K, val column: Int)

/** One handler for the table: the rows are equally high, so the hit is arithmetic. */
private fun <T : Any, K : Any> Modifier.gestures(
    state: MtTableState<K>,
    data: State<TableData<T, K>>,
    scrollbarPx: Float,
): Modifier = pointerInput(state, scrollbarPx) {
    var last: LastClick? = null

    fun target(at: Offset): Target<K>? {
        val row = state.rowAt(at.y) ?: return null
        val key = data.value.keys.keyAt(row) ?: return null
        return Target(row, key, columnAt(state.view.slots, at.x, state.view.gap))
    }

    fun hit(gesture: MtTableGesture, target: Target<K>, at: Offset, shift: Boolean, command: Boolean) {
        val column = data.value.columns.getOrNull(target.column) ?: return
        val slot = state.view.slots.getOrNull(target.column) ?: return
        val origin = state.view.origin
        val cell = state.cellRect(target.row, slot).translate(origin)
        data.value.onHit(MtTableHit(gesture, target.key, column.key, cell, origin + at, shift, command))
    }

    fun menu(at: Offset, shift: Boolean, command: Boolean) {
        val target = target(at) ?: return
        state.select(state.selection.menu(data.value.keys, target.key))
        hit(MtTableGesture.Menu, target, at, shift, command)
    }

    fun click(target: Target<K>, change: PointerInputChange, shift: Boolean, command: Boolean) {
        val rows = data.value.keys
        val check = data.value.columns.getOrNull(target.column)?.checkColor != null
        val selection = state.selection
        state.select(
            when {
                shift -> selection.extend(rows, target.key)
                command || check -> selection.toggle(rows, target.key)
                else -> selection.focus(rows, target.key)
            },
        )
        state.view.clickedAt = change.uptimeMillis
        val before = last
        val plain = !shift && !command && !check
        val double = plain && before != null && before.key == target.key && before.column == target.column &&
            change.uptimeMillis - before.time <= viewConfiguration.doubleTapTimeoutMillis
        last = if (plain && !double) LastClick(target.key, target.column, change.uptimeMillis) else null
        // A check box only marks: nothing is opened by it.
        if (check) return
        hit(if (double) MtTableGesture.DoubleClick else MtTableGesture.Click, target, change.position, shift, command)
    }

    awaitEachGesture {
        val event = awaitPress()
        val down = event.changes.first()
        if (down.isConsumed || down.position.x >= size.width - scrollbarPx) return@awaitEachGesture
        // The field in edit handles its own pointer.
        state.editing?.let { cell ->
            val rect = state.boundsOf(cell.key, cell.column)?.translate(-state.view.origin)
            if (rect != null && rect.inflate(TableMetrics.FieldPadding.toPx()).contains(down.position)) return@awaitEachGesture
        }
        val modifiers = event.keyboardModifiers
        val apple = data.value.apple
        val shift = modifiers.isShiftPressed
        val command = modifiers.isMetaPressed || (!apple && modifiers.isCtrlPressed)
        if (down.type == PointerType.Mouse) {
            val secondary = event.buttons.isSecondaryPressed
            if (!secondary && !event.buttons.isPrimaryPressed) return@awaitEachGesture
            // Before the release: a field in edit loses the focus and writes.
            state.focus()
            // A browser on a Mac may report Ctrl+click as the primary button with Ctrl held.
            if (secondary || (apple && modifiers.isCtrlPressed)) {
                down.consume()
                menu(down.position, shift, command)
                return@awaitEachGesture
            }
            val pressed = target(down.position)
            val up = awaitRelease(down, slop = null) ?: return@awaitEachGesture
            val released = target(up.position) ?: return@awaitEachGesture
            if (pressed?.key == released.key) click(released, up, shift, command)
        } else {
            var held = false
            val up = try {
                withTimeout(viewConfiguration.longPressTimeoutMillis) { awaitRelease(down, viewConfiguration.touchSlop) }
            } catch (_: PointerEventTimeoutCancellationException) {
                held = true
                null
            }
            if (held) {
                state.focus()
                menu(down.position, shift, command)
                // Before the list sees the finger: it would scroll under the menu.
                do {
                    val next = awaitPointerEvent(PointerEventPass.Initial)
                    next.changes.forEach { it.consume() }
                } while (next.changes.any { it.pressed })
            } else if (up != null) {
                state.focus()
                target(up.position)?.let { click(it, up, shift, command) }
            }
        }
    }
}

/** `awaitFirstDown` does not see the secondary button on the web and desktop. */
private suspend fun AwaitPointerEventScope.awaitPress(): PointerEvent {
    while (true) {
        val event = awaitPointerEvent()
        if (event.type == PointerEventType.Press && event.changes.isNotEmpty()) return event
    }
}

/** `null` — the gesture became something else: scrolling, or a finger that moved further than [slop]. */
private suspend fun AwaitPointerEventScope.awaitRelease(down: PointerInputChange, slop: Float?): PointerInputChange? {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return null
        if (change.isConsumed) return null
        if (slop != null && (change.position - down.position).getDistance() > slop) return null
        if (!change.pressed) return change
    }
}

/** The keys the table takes itself. */
private fun <T : Any, K : Any> tableKey(state: MtTableState<K>, data: TableData<T, K>, event: KeyEvent): Boolean {
    val down = event.type == KeyEventType.KeyDown
    val edit = state.session
    if (edit != null) {
        // Keys of the field bubble up here: they stay its own.
        if (edit.holdsFocus) return false
        if (!edit.reached) return down && bufferKey(state, event)
    }
    if (!down) return false
    if (event.key == Key.Escape) {
        return when {
            edit != null -> {
                state.closeEditor()
                true
            }
            state.marked.isNotEmpty() -> {
                state.clearMarks()
                true
            }
            else -> false
        }
    }
    val shortcut = shortcutOf(event) ?: return false
    val rows = data.keys
    if (shortcut.command) {
        if (shortcut.key != Key.A || shortcut.shift) return false
        state.select(state.selection.markAll(rows))
        return true
    }
    if (shortcut.key == Key.Spacebar) {
        val current = state.current?.takeIf { rows.indexOf(it) != null } ?: return false
        state.select(state.selection.toggle(rows, current))
        return true
    }
    val page = (state.list.layoutInfo.viewportSize.height / state.view.rowPx).toInt() - 1
    val step = when (shortcut.key) {
        Key.DirectionUp -> -1
        Key.DirectionDown -> 1
        Key.PageUp -> -page.coerceAtLeast(1)
        Key.PageDown -> page.coerceAtLeast(1)
        Key.MoveHome -> Int.MIN_VALUE
        Key.MoveEnd -> Int.MAX_VALUE
        else -> return false
    }
    if (rows.size == 0) return false
    state.select(state.selection.move(rows, step, shortcut.shift))
    state.current?.let { state.reveal(it) }
    return true
}

/** They place the cursor: what is typed next goes there. */
private val cursorKeys = setOf(Key.DirectionLeft, Key.DirectionRight, Key.MoveHome, Key.MoveEnd)

/** A key pressed before the field got the focus; `false` — a combination, not for a field. */
private fun <K : Any> bufferKey(state: MtTableState<K>, event: KeyEvent): Boolean {
    // Kept in its turn: the field decides by its text whose the combination is.
    if (shortcutOf(event) == UndoShortcut) {
        state.press(EarlyKey.Undo)
        return true
    }
    if (event.isCtrlPressed || event.isMetaPressed) return false
    earlyKeyOf(event)?.takeUnless { capturesPageKeys && it is EarlyKey.Text }?.let(state::press)
    return true
}
