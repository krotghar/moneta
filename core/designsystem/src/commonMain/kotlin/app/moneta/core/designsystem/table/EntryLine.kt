package app.moneta.core.designsystem.table

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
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
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.designsystem.component.EarlyKey
import app.moneta.core.designsystem.component.FieldKeys
import app.moneta.core.designsystem.component.KeyOwner
import app.moneta.core.designsystem.component.KeyOwners
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.PageKey
import app.moneta.core.designsystem.component.ShortcutRegistry
import app.moneta.core.designsystem.component.UndoShortcut
import app.moneta.core.designsystem.component.capturesPageKeys
import app.moneta.core.designsystem.component.currentShortcuts
import app.moneta.core.designsystem.component.earlyKeyOf
import app.moneta.core.designsystem.component.keyPage
import app.moneta.core.designsystem.component.menuBest
import app.moneta.core.designsystem.component.menuEntries
import app.moneta.core.designsystem.component.menuMaxHeight
import app.moneta.core.designsystem.component.menuPlace
import app.moneta.core.designsystem.component.menuStep
import app.moneta.core.designsystem.component.shortcutOf
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.CATEGORY_CIRCLE_ALPHA
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import kotlin.math.roundToInt

/** A field of [MtEntryLine] in the column [key]; `check` — the place of the check box. */
@Immutable
class MtLineField(
    val key: String,
    /**
     * Asked whenever the field opens. `onCommit` is called every time the field is left, for an unchanged text too, and
     * gets what the caller is to keep; an item taken from [options] is told by its `onClick` instead.
     */
    val edit: () -> MtCellEdit,
    /** The list under the open field for the typed text; an empty one — the user has typed nothing yet. */
    val options: ((text: String) -> List<MtMenuEntry>)? = null,
    /** Enter and Tab take the text as it is, and an item only once the arrows have chosen it. Otherwise — the best match. */
    val free: Boolean = false,
    /** [options] has chosen and ordered the items for the typed text itself: the first one is the best match. */
    val ranked: Boolean = false,
    /** The list stays closed until something is typed, Down is pressed or the field is clicked. */
    val quiet: Boolean = false,
    /** A choice from a few in a narrow column: the closed field is a filled button with an arrow. */
    val menu: Boolean = false,
    /** Tab goes past the field while `false`. */
    val enabled: () -> Boolean = { true },
    /** An item that does something instead of filling the field: not taken when the field is merely left. */
    val isAction: (MtMenuEntry.Item) -> Boolean = { false },
    /** The field while it is closed. */
    val draw: MtCellScope.() -> Unit,
)

/** The line for new records under the header of an [MtTable]. Its lambdas are asked at the moment of the key. */
@Immutable
class MtEntryLine(
    val state: MtLineState,
    /** In the order of Tab. */
    val fields: List<MtLineField>,
    /** Enter, once the field is accepted. Returns the field to go to; `null` — the cursor leaves the line. */
    val onEnter: () -> String?,
    val onEscape: () -> Unit,
    /** Something in the line is not saved: Ctrl/Cmd+Z does not go to the shell. */
    val hasText: () -> Boolean,
)

private const val LINE = "line"

/**
 * The cursor of an [MtEntryLine]: which field is open and what is typed in it. The line has the keys of the page from the
 * call of [open] on, before any frame, and gives them back to the [table] when it closes.
 */
@Stable
class MtLineState internal constructor(private val table: MtTableState<*>) {
    private var line: MtEntryLine? = null
    internal var shortcuts: ShortcutRegistry? = null

    /** How the open field is being closed, for `MtCellEdit.onClose`. */
    private var outcome = MtCellOutcome.Cancelled

    internal val input = CellInput(
        object : CellTable<String> {
            override fun editOf(cell: MtCell<String>): MtCellEdit? = fieldOf(cell.column)?.edit?.invoke()?.let { edit ->
                MtCellEdit(
                    edit.initial, edit.description, edit.onCommit, edit.keyboardType, edit.end,
                    onRefused = edit.onRefused, onClose = { _, text -> edit.onClose(outcome, text) },
                )
            }

            override fun next(from: MtCell<String>, move: CellMove): MtCell<String>? =
                nextField(from.column, if (move == CellMove.Previous) -1 else 1)?.let { MtCell(LINE, it) }
        },
    )
    internal val field = CellFocus()

    /** The list under the open field, as it is shown: what Enter takes is what the user sees. */
    internal var entries by mutableStateOf<List<MtMenuEntry>>(emptyList())
        private set

    /** Among [items]; −1 — nothing is chosen. */
    internal var cursor by mutableIntStateOf(-1)
        private set
    internal val items: List<MtMenuEntry.Item> get() = entries.filterIsInstance<MtMenuEntry.Item>().filter { it.enabled }

    /** The arrows have chosen the item under the [cursor]. */
    private var chosen = false

    /** The list of a [MtLineField.quiet] field has been asked for since the field opened. */
    private var asked = false

    /** The text that was not accepted, and the opening it was typed in. */
    private var rejected by mutableStateOf<Pair<MtCellEdit, String>?>(null)
    internal val isRejected: Boolean get() = input.open?.let { it.refused != null || rejected == it.edit to it.value.text } == true

    /** The key of the open field; `null` — the cursor is not in the line. What is typed in the others the caller keeps. */
    val open: String? get() = input.open?.cell?.column

    /** The open field has a text that `onCommit` has not got yet. */
    val edited: Boolean get() = input.open?.let(::isEdited) == true

    /** Before the first [open], and again whenever the caller makes a new [line]. */
    fun bind(line: MtEntryLine) {
        this.line = line
    }

    /** Writes the open cell of the table and the open field of the line, then opens [field]; [typed] takes the place of its text. */
    fun open(field: String, typed: String = "") {
        keys.flush()
        if (input.open == null) table.finishEditor()
        moves++
        change {
            val now = input.open
            if (now == null || accept(now, leaving = true)) {
                if (input.open == null) show(field, typed)
            } else {
                // The cursor is asked back to the text that is not accepted.
                this.field.left = false
                if (!this.field.focused) focusAsked++
                KeyOwners.setBase(keys)
            }
        }
    }

    /** The open field has to take the focus again. */
    internal var focusAsked by mutableIntStateOf(0)
        private set

    /** Gives the text of the open field to its `onCommit` and closes it; `false` — not accepted, the field stays. */
    fun finish(): Boolean {
        keys.flush()
        moves++
        var accepted = true
        change { input.open?.let { accepted = accept(it, leaving = true) } }
        return accepted
    }

    /** Closes the field without a write. */
    fun close() {
        moves++
        change { input.open?.let { close(if (isRejected) MtCellOutcome.NotWritten else MtCellOutcome.Cancelled) } }
    }

    /** Counts the calls from outside: a listener that has moved the cursor itself is not overruled. */
    private var moves = 0

    private val keys = FieldKeys(
        shown = { input.open?.value ?: TextFieldValue() },
        press = ::press,
        isOpen = { hasKeys() },
        command = { key -> command(key) },
        free = {
            if (!hasKeys()) KeyOwners.release(owner)
            false
        },
    )

    private val owner: KeyOwner get() = keys

    /** A text that is not accepted keeps the keys until somebody else has the focus. */
    private fun hasKeys(): Boolean = input.open != null && !(field.left && shortcuts?.focusTaken == true)

    private fun command(key: PageKey): Boolean {
        val shortcut = keyPage?.eventOf(key)?.let(::shortcutOf)
        return shortcut?.command == true && shortcuts?.press(shortcut, inField = true) == true
    }

    private fun fieldOf(key: String?): MtLineField? = line?.fields?.firstOrNull { it.key == key }

    /** Round the line; asked after the field is accepted: that may have changed which ones are enabled. */
    private fun nextField(from: String, step: Int): String? {
        val fields = line?.fields.orEmpty()
        val at = fields.indexOfFirst { it.key == from }
        return (1..fields.size).map { fields[(at + step * it).mod(fields.size)] }.firstOrNull { it.enabled() }?.key
    }

    private fun isEdited(now: OpenCell<String>): Boolean =
        now.refused != null || now.value.text != now.edit.initial || now.past.isNotEmpty()

    internal fun press(key: EarlyKey) {
        var passed = false
        change {
            val now = input.open ?: return@change
            when (key) {
                is EarlyKey.Enter -> leaveBy(now) { line?.onEnter?.invoke() }
                is EarlyKey.Tab -> leaveBy(now) { nextField(now.cell.column, if (key.shift) -1 else 1) }
                EarlyKey.Escape -> line?.onEscape?.invoke()
                EarlyKey.Up -> step(-1)
                EarlyKey.Down -> step(1)
                EarlyKey.Undo -> when {
                    now.refused != null || now.value.text != now.edit.initial -> typing { input.press(key) }
                    line?.hasText?.invoke() != true -> passed = true
                }
                is EarlyKey.Text, EarlyKey.Backspace, is EarlyKey.Edit -> typing { input.press(key) }
            }
        }
        if (passed) shortcuts?.pass(UndoShortcut)
    }

    private inline fun leaveBy(now: OpenCell<String>, next: () -> String?) {
        val before = moves
        if (!accept(now) || moves != before) return
        val target = next()
        if (target != null && moves == before && input.open == null) show(target)
    }

    /** A click on [item] of the list. */
    internal fun choose(item: MtMenuEntry.Item) {
        keys.flush()
        change {
            val now = input.open ?: return@change
            val before = moves
            close(MtCellOutcome.Written)
            item.onClick()
            val target = nextField(now.cell.column, 1)
            if (target != null && moves == before && input.open == null) show(target)
        }
    }

    /** The field has made a change itself. In a browser only after a key it was left: all the others come from the page. */
    internal fun hear(next: TextFieldValue) {
        val before = field.given
        field.hear(next)
        if (capturesPageKeys && next.text != before.text && !keys.isWaiting) return
        change { typing { input.hear(before, next, late = field.shownEdit !== input.open?.edit) } }
    }

    private inline fun typing(action: () -> Unit) {
        val before = input.open
        action()
        val now = input.open ?: return
        if (before == null || now.value.text != before.value.text || isEdited(now) != isEdited(before)) list(now)
    }

    private fun list(now: OpenCell<String>) {
        val field = fieldOf(now.cell.column)
        chosen = false
        if (!isListed(now)) {
            entries = emptyList()
            cursor = -1
            return
        }
        val query = if (isEdited(now)) now.value.text else ""
        val offered = field?.options?.invoke(query).orEmpty()
        entries = if (field?.ranked == true) offered else menuEntries(offered, query)
        cursor = when {
            !isEdited(now) -> items.indexOfFirst { it.selected }
            field?.free == true || query.isBlank() || items.isEmpty() -> -1
            field?.ranked == true -> 0
            else -> menuBest(items, query)
        }
    }

    private fun isListed(now: OpenCell<String>): Boolean =
        fieldOf(now.cell.column)?.quiet != true || asked || isEdited(now) && now.value.text.isNotBlank()

    /** Opens the list of the open field; `false` — it is there already. */
    private fun askList(): Boolean {
        val now = input.open ?: return false
        if (isListed(now)) {
            asked = true
            return false
        }
        asked = true
        list(now)
        return true
    }

    /** A click on the field, open or not. */
    internal fun click(key: String) {
        if (open != key) open(key)
        if (open == key) askList()
    }

    private fun step(delta: Int) {
        // The press that opens the list chooses nothing: nobody has seen the items yet.
        if (delta > 0 && askList()) return
        if (items.isEmpty()) return
        cursor = menuStep(cursor, delta, items.size)
        chosen = true
    }

    private fun show(key: String, typed: String = "") {
        asked = false
        input.open(MtCell(LINE, key), typed)
        input.open?.let(::list)
    }

    private fun close(outcome: MtCellOutcome) {
        this.outcome = outcome
        input.cancel()
    }

    /** [leaving] — not by Enter, Tab or a click on an item: what an item does is not asked for. */
    private fun accept(now: OpenCell<String>, leaving: Boolean = false): Boolean {
        val field = fieldOf(now.cell.column)
        val text = now.value.text
        val takesItem = field?.options != null && (chosen || !field.free && isEdited(now) && text.isNotBlank())
        when {
            now.refused != null -> return false
            takesItem -> {
                val item = items.getOrNull(cursor) ?: return reject(now)
                if (leaving && field.isAction(item)) {
                    close(MtCellOutcome.Cancelled)
                } else {
                    close(MtCellOutcome.Written)
                    item.onClick()
                }
            }
            now.edit.onCommit(text) -> if (input.open?.edit === now.edit) close(MtCellOutcome.Written)
            else -> return reject(now)
        }
        return true
    }

    private fun reject(now: OpenCell<String>): Boolean {
        rejected = now.edit to now.value.text
        return false
    }

    private var depth = 0
    private var leaving = false

    /** Everything that opens, closes or moves the field goes through here, and the keys and the focus follow it once. */
    private inline fun change(action: () -> Unit) {
        val before = input.open
        depth++
        try {
            action()
        } finally {
            if (--depth == 0) follow(before, input.open)
        }
    }

    private fun follow(before: OpenCell<String>?, now: OpenCell<String>?) {
        if (now != null && now.edit !== before?.edit) {
            // For the platforms where the keys come through the focus: until the field has it, they are heard over the table.
            if (before == null) table.focus()
            field.left = false
            if (!field.focused) field.awaited = true
            KeyOwners.setBase(keys)
        }
        if (now == null && before != null) {
            field.awaited = false
            KeyOwners.release(keys)
            if (!leaving) {
                field.focused = false
                table.focus()
            }
            shortcuts?.fieldClosed()
            table.view.cellClosed()
        }
    }

    /** The user has gone elsewhere, and the keys are not given to the table. A text that is not accepted stays open. */
    internal fun leave() {
        if (input.open == null) return
        leaving = true
        try {
            finish()
        } finally {
            leaving = false
        }
    }

    /** The line goes off the screen, and nothing may stay open behind it. */
    internal fun abandon() {
        leave()
        leaving = true
        try {
            close()
        } finally {
            leaving = false
        }
    }

    internal fun focused(now: Boolean) {
        val before = field.focused
        field.focused = now
        if (!now) {
            if (before) {
                leave()
                field.left = input.open != null
            }
            return
        }
        field.awaited = false
        field.left = false
        if (input.open != null) KeyOwners.setBase(keys)
    }

    /** A key heard over the table while the field is on its way. */
    internal fun hearsEarly(event: KeyEvent): Boolean {
        if (!field.awaited || input.open == null || event.type != KeyEventType.KeyDown) return false
        return takes(event) || !capturesPageKeys && (earlyKeyOf(event) as? EarlyKey.Text)?.also(::press) != null
    }

    /** The keys the field does not hear of: they are the line's. */
    internal fun takes(event: KeyEvent): Boolean {
        val now = input.open ?: return false
        if (event.type != KeyEventType.KeyDown) return event.key == Key.Escape
        if (shortcutOf(event) == UndoShortcut) {
            press(EarlyKey.Undo)
            return true
        }
        if (event.key in textCursorKeys && (event.isCtrlPressed || event.isMetaPressed || event.isAltPressed)) input.touch()
        if (event.isCtrlPressed || event.isMetaPressed) return false
        val key = earlyKeyOf(event) ?: return false
        if (key is EarlyKey.Text || now.value.composition != null && (key == EarlyKey.Backspace || key is EarlyKey.Edit)) return false
        // The line may close now, and the release of the key is then heard by the table.
        if (key == EarlyKey.Escape) table.view.escapeTaken = true
        press(key)
        return true
    }

    /** The first click of a series has opened the field: the next ones would put the cursor inside its text. */
    internal fun clicked(time: Long) {
        table.view.clickedAt = time
    }

    internal fun isExtraClick(time: Long): Boolean = table.view.isExtraClick(time)

    /** A cell of the table has opened by itself: the keys are its already. */
    @Composable
    internal fun YieldToTable() {
        val editing = table.editing != null
        LaunchedEffect(editing) { if (editing) leave() }
    }
}

private val textCursorKeys = setOf(Key.DirectionLeft, Key.DirectionRight, Key.MoveHome, Key.MoveEnd)

/** Leaves the screen together with the caller: what is typed goes to `onCommit`, the keys to nobody. */
@Composable
fun rememberMtLineState(table: MtTableState<*>): MtLineState {
    val state = remember(table) { MtLineState(table) }
    val shortcuts = currentShortcuts()
    SideEffect { state.shortcuts = shortcuts }
    DisposableEffect(state) { onDispose { state.abandon() } }
    return state
}

private val LineHeight = 46.dp
private val FieldHeight = 28.dp
private val FieldShape = RoundedCornerShape(6.dp)

/** Wide enough for a word in the place of the check box and for a date with its year. */
private val LeastOpenWidth = 96.dp
private val ListWidth = 300.dp
private val ListLimit = 420.dp

/** A date with its year takes all of the narrowest column: its field grows into the gaps around it. */
private val NarrowField = 70.dp
private val NarrowGrowth = 4.dp

/** A [MtLineField.menu] in the place of the check box: room for its icon and arrow. */
private val MenuWidth = 34.dp
private val MenuGrowth = 4.dp
private val MenuIcon = 16.dp

@Composable
internal fun EntryLineRow(line: MtEntryLine, columns: List<String>, slots: List<ColumnSlot>, painter: CellPainter) {
    val density = LocalDensity.current
    fun slotOf(field: MtLineField): ColumnSlot? {
        val slot = slots.getOrNull(columns.indexOf(field.key)) ?: return null
        if (field.menu) return with(density) { ColumnSlot(slot.x - MenuGrowth.toPx(), maxOf(slot.width + MenuGrowth.toPx(), MenuWidth.toPx())) }
        val growth = with(density) { NarrowGrowth.toPx() }
        val narrow = with(density) { slot.width >= 40.dp.toPx() && slot.width + 2 * growth < NarrowField.toPx() }
        return if (narrow) ColumnSlot(slot.x - growth, slot.width + 2 * growth) else slot
    }
    val state = line.state
    val colors = MonetaTheme.colors
    var bounds by remember { mutableStateOf(Rect.Zero) }
    SideEffect { state.bind(line) }
    state.YieldToTable()
    val shortcuts = currentShortcuts()
    DisposableEffect(state, shortcuts) {
        val elsewhere: (Offset) -> Unit = { if (!bounds.contains(it)) state.leave() }
        shortcuts?.presses?.add(elsewhere)
        onDispose {
            shortcuts?.presses?.remove(elsewhere)
            state.abandon()
        }
    }
    Box(
        Modifier.fillMaxWidth().height(LineHeight)
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .drawBehind {
                drawRect(colors.surfaceContainerLow)
                drawRect(colors.outlineVariant, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        line.fields.forEach { field ->
            val slot = slotOf(field) ?: return@forEach
            if (field.key != state.open) ClosedField(state, field, slot, painter)
        }
        val open = line.fields.firstOrNull { it.key == state.open }
        val slot = open?.let(::slotOf)
        // The column of the open field has gone, as on a narrower window.
        val lost = state.open != null && slot == null
        LaunchedEffect(lost) { if (lost) state.abandon() }
        if (open != null && slot != null) OpenField(state, open, slot, painter)
    }
}

@Composable
private fun ClosedField(state: MtLineState, field: MtLineField, slot: ColumnSlot, painter: CellPainter) {
    val colors = MonetaTheme.colors
    val edit = field.edit()
    val enabled = field.enabled()
    Box(
        Modifier.offset { IntOffset(slot.x.roundToInt(), 0) }
            .size(with(LocalDensity.current) { slot.width.toDp() }, FieldHeight)
            .then(
                if (enabled) {
                    Modifier.background(if (field.menu) colors.secondaryContainer else colors.surfaceContainerLowest, FieldShape)
                        .border(1.dp, if (field.menu) colors.outline else colors.outlineVariant, FieldShape)
                } else {
                    Modifier
                },
            )
            .semantics {
                contentDescription = listOf(edit.description, edit.initial).filter { it.isNotEmpty() }.joinToString(": ")
                if (enabled) {
                    onClick {
                        state.click(field.key)
                        true
                    }
                }
            }
            .pointerInput(state, field.key, enabled) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (!enabled || !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                    down.consume()
                    state.clicked(down.uptimeMillis)
                    state.click(field.key)
                }
            }
            .drawBehind { drawField(field, painter, edit.end) },
    )
}

private fun DrawScope.drawField(field: MtLineField, painter: CellPainter, end: Boolean) {
    if (field.menu) {
        val icon = MenuIcon.toPx()
        val left = (size.width - 2 * icon) / 2
        field.draw(painter.cell(this, ColumnSlot(left, icon), end = false, strong = false))
        painter.icon(this, "arrow_drop_down", Offset(left + icon, (size.height - icon) / 2), icon, painter.content)
        return
    }
    val pad = when {
        size.width < 40.dp.toPx() -> ((size.width - 18.dp.toPx()) / 2).coerceAtLeast(0f)
        size.width < NarrowField.toPx() -> NarrowGrowth.toPx()
        else -> TableMetrics.FieldPadding.toPx()
    }
    field.draw(painter.cell(this, ColumnSlot(pad, size.width - 2 * pad), end, strong = false))
}

@Composable
private fun OpenField(state: MtLineState, field: MtLineField, slot: ColumnSlot, painter: CellPainter) {
    val open = state.input.open ?: return
    val slotWidth = with(LocalDensity.current) { slot.width.toDp() }
    val width = max(slotWidth, LeastOpenWidth)
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = { state.press(EarlyKey.Escape) })
    Box(
        Modifier.offset { IntOffset(slot.x.roundToInt(), 0) }
            .size(width, FieldHeight)
            .onPreviewKeyEvent(state::takes)
            .pointerInput(state, field.key) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (!state.isExtraClick(down.uptimeMillis)) {
                        state.input.touch()
                        state.click(field.key)
                        return@awaitEachGesture
                    }
                    down.consume()
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        val hint = open.value.text.isEmpty() && open.edit.initial.isEmpty()
        LineText(state, open, Modifier.drawBehind { if (hint) drawField(field, painter, open.edit.end) })
        if (state.entries.isNotEmpty()) OptionList(state, max(width, ListWidth))
    }
}

@Composable
private fun LineText(state: MtLineState, open: OpenCell<String>, hint: Modifier) {
    val colors = MonetaTheme.colors
    val edit = open.edit
    val requester = remember { FocusRequester() }
    state.field.turn
    SideEffect { state.field.composed(open) }
    DisposableEffect(state) { onDispose { state.field.focused = false } }
    BasicTextField(
        open.value,
        state::hear,
        Modifier
            .fillMaxWidth()
            .focusRequester(requester)
            .onFocusChanged { state.focused(it.isFocused) }
            .semantics {
                contentDescription = edit.description
                onClick {
                    requester.requestFocus()
                    state.click(open.cell.column)
                    true
                }
            },
        textStyle = cellTextStyle().copy(
            color = colors.onSurface,
            textAlign = if (edit.end) TextAlign.End else TextAlign.Start,
            fontFeatureSettings = if (edit.end) "tnum" else null,
        ),
        keyboardOptions = KeyboardOptions(keyboardType = edit.keyboardType, imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { state.press(EarlyKey.Enter(shift = false)) }),
        singleLine = true,
        cursorBrush = SolidColor(colors.primary),
        decorationBox = { field ->
            Box(
                Modifier.fillMaxSize()
                    .background(colors.surfaceContainerLowest, FieldShape)
                    .border(2.dp, if (state.isRejected) colors.error else colors.primary, FieldShape)
                    .then(hint)
                    .padding(horizontal = TableMetrics.FieldPadding),
                contentAlignment = Alignment.CenterStart,
            ) { Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { field() } }
        },
    )
    LaunchedEffect(edit, state.focusAsked) { if (!state.field.focused && state.input.open != null) requester.requestFocus() }
}

/** Under the open field; the focus and all the keys stay in the field. */
@Composable
private fun OptionList(state: MtLineState, width: Dp) {
    val colors = MonetaTheme.colors
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    var anchor by remember { mutableStateOf(IntRect.Zero) }
    val gap = with(density) { 6.dp.roundToPx() }
    val margin = with(density) { 8.dp.roundToPx() }
    val position = remember(gap, margin) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset =
                menuPlace(anchorBounds, windowSize, popupContentSize, gap, margin, keep = false).offset
        }
    }
    val limit = with(density) { menuMaxHeight(anchor, window.height, gap, margin, ListLimit.roundToPx()).toDp() }
    val widest = with(density) { (window.width - 2 * margin).toDp() }
    Box(
        Modifier.fillMaxSize().onGloballyPositioned {
            val at = it.boundsInWindow()
            anchor = IntRect(at.left.roundToInt(), at.top.roundToInt(), at.right.roundToInt(), at.bottom.roundToInt())
        },
    ) {
        Popup(popupPositionProvider = position, properties = PopupProperties(focusable = false)) {
            Column(
                Modifier.width(min(width, widest))
                    .heightIn(max = limit)
                    .shadow(8.dp, MtShapes.md)
                    .clip(MtShapes.md)
                    .background(colors.surfaceContainer)
                    .border(1.dp, colors.outlineVariant, MtShapes.md)
                    .padding(6.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                val items = state.items
                state.entries.forEach { entry ->
                    when (entry) {
                        MtMenuEntry.Divider -> Box(Modifier.padding(vertical = 5.dp).fillMaxWidth().height(1.dp).background(colors.outlineVariant))
                        is MtMenuEntry.Header -> Text(
                            entry.text,
                            Modifier.padding(start = 9.dp, end = 9.dp, top = 8.dp, bottom = 3.dp),
                            style = MonetaTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        is MtMenuEntry.Item -> Option(entry, atCursor = items.getOrNull(state.cursor) === entry) { state.choose(entry) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Option(item: MtMenuEntry.Item, atCursor: Boolean, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val view = remember { BringIntoViewRequester() }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    LaunchedEffect(atCursor) { if (atCursor) view.bringIntoView() }
    val content = if (atCursor) colors.onSecondaryContainer else colors.onSurface
    Row(
        Modifier.fillMaxWidth()
            .bringIntoViewRequester(view)
            .heightIn(min = 32.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (atCursor) colors.secondaryContainer else if (hovered) colors.surfaceContainerHigh else Color.Transparent)
            .focusProperties { canFocus = false }
            .clickable(interaction, indication = null, enabled = item.enabled, role = Role.Button, onClick = onClick)
            .semantics { if (atCursor) selected = true }
            .padding(start = if (item.indented) 25.dp else 9.dp, end = 9.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val icon = item.icon
        val avatar = item.avatar
        if (icon != null && avatar != null) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(avatar.copy(alpha = CATEGORY_CIRCLE_ALPHA)), contentAlignment = Alignment.Center) {
                MtIcon(icon, size = 14.dp, tint = avatar)
            }
        } else if (icon != null) {
            MtIcon(icon, size = 20.dp, tint = content)
        }
        Text(
            withCurrencyGlyphs(item.text),
            Modifier.weight(1f),
            style = MonetaTheme.typography.bodyMedium.copy(fontWeight = if (item.selected || item.heads) FontWeight.SemiBold else FontWeight.Normal),
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        item.trailing?.let {
            Text(
                withCurrencyGlyphs(it),
                style = MonetaTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum", fontSize = 13.sp),
                color = if (item.trailingError) colors.error else colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (item.selected) MtIcon("check", size = 18.dp, tint = content)
    }
}
