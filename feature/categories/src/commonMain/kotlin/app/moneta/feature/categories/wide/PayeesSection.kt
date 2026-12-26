package app.moneta.feature.categories.wide

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtCardLayout
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtSectionEmpty
import app.moneta.core.designsystem.component.MtSectionHeaderSlot
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideIconButton
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.component.menuAnchor
import app.moneta.core.designsystem.component.rememberMtCardState
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.table.MtSort
import app.moneta.core.designsystem.table.MtTable
import app.moneta.core.designsystem.table.MtTableColumn
import app.moneta.core.designsystem.table.MtTableGesture
import app.moneta.core.designsystem.table.mtCheckColumn
import app.moneta.core.designsystem.table.rememberMtTableState
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.categories.logic.PayeeRowUi
import app.moneta.feature.categories.state.DirectoryEdits
import app.moneta.feature.categories.state.PayeeSort
import app.moneta.feature.categories.state.PayeeTableState
import app.moneta.feature.categories.state.PayeeTableViewModel
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import kotlin.uuid.Uuid

private const val SEARCH_HINT = "Найти получателя"

private sealed interface PayeeMenu {
    val anchor: Rect

    /** Of a row, by the right button. */
    data class Row(val id: String, override val anchor: Rect) : PayeeMenu

    /** «Объединить с…» of one payee. */
    data class Target(val from: String, override val anchor: Rect) : PayeeMenu

    /** Which of the marked ones keeps its name. */
    data class Keep(val marked: Set<String>, override val anchor: Rect) : PayeeMenu
}

private val PayeeRowUi.key: String get() = id.value.toString()

private fun payeeId(key: String) = PayeeId(Uuid.parse(key))

/** Payees of a wide window. */
@Composable
fun PayeesSection(header: MtSectionHeaderSlot) {
    val viewModel = koinViewModel<PayeeTableViewModel>()
    val edits = koinInject<DirectoryEdits>()
    val state by viewModel.state.collectAsState()
    val card = rememberMtCardState(Saver<String?, String>(save = { it.orEmpty() }, restore = { it.ifEmpty { null } }))
    val table = rememberMtTableState<String>()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val guard = LocalLeaveGuard.current
    var menu by remember { mutableStateOf<PayeeMenu?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    val byKey = remember(state.all) { state.all.associateBy { it.key } }
    val overlays = LocalWindowLayout.current.size?.cardOverlays == true

    val searchFocus = remember { FocusRequester() }
    // The release of the Esc that left the search comes to the table and must not go «back».
    var releaseDue by remember { mutableStateOf(false) }
    MtShortcuts { shortcut ->
        val asked = (shortcut.key == Key.Slash && !shortcut.command || shortcut.key == Key.F && shortcut.command) &&
            !shortcut.shift && menu == null
        if (asked) searchFocus.requestFocus()
        asked
    }
    var seen by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(card.shown, byKey) {
        val key = card.shown ?: return@LaunchedEffect
        if (key in byKey) seen = key else if (seen == key) card.replace(null)
    }
    LaunchedEffect(card.shown, state.rows) { card.shown?.let(table::select) }

    /** A write that takes away the payee of the card asks first about the name typed in it. */
    fun guarded(gone: Collection<String>, write: () -> Unit) {
        if (guard != null && card.shown in gone) guard.leave(write) else write()
    }
    fun merge(from: Collection<String>, into: String) {
        // Read before the question: «Не сохранять» closes the card.
        val showing = card.shown in from
        guarded(from) {
            viewModel.merge(from.map(::payeeId), payeeId(into)) {
                table.clearMarks()
                if (showing && (card.shown == null || card.shown in from)) card.replace(into)
            }
        }
    }
    // The card of a payee that is gone closes by itself, above.
    fun delete(key: String) = guarded(listOf(key)) { viewModel.delete(payeeId(key)) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            header {}
            if (!state.isLoading && state.all.isEmpty()) {
                MtSectionEmpty("storefront", "Получателей пока нет", "Они появляются сами, когда их указывают в операции.")
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Search(state.query, searchFocus, viewModel::setQuery) { byEscape ->
                        releaseDue = byEscape
                        table.focus()
                    }
                    Text(
                        "Отметьте двух и объедините, если это одно и то же",
                        style = MonetaTheme.typography.bodySmall,
                        color = MonetaTheme.colors.onSurfaceVariant,
                    )
                }
                MtCardLayout(
                    state = card,
                    main = {
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f)) {
                                MtTable(
                                    rows = state.rows,
                                    key = { it.key },
                                    columns = columns(state),
                                    state = table,
                                    rowDescription = { "${it.name}, ${it.subtitle}" },
                                    // A check box moves the cursor too: while rows are marked the card does not follow it.
                                    onCurrent = { key -> if (!overlays && table.marked.isEmpty()) card.show(key) },
                                    onHit = { hit ->
                                        if (hit.gesture == MtTableGesture.Menu) {
                                            // The cursor has moved to the row: a menu is no reason to leave the card.
                                            if (guard?.asking == true) guard.stay()
                                            menu = PayeeMenu.Row(hit.key, Rect(hit.at, hit.at))
                                        } else {
                                            renaming = null
                                            card.show(hit.key)
                                        }
                                    },
                                    onKey = { event ->
                                        if (event.key != Key.Escape) {
                                            false
                                        } else {
                                            val taken = event.type == KeyEventType.KeyUp && releaseDue
                                            releaseDue = false
                                            taken
                                        }
                                    },
                                    sort = MtSort(state.sort.key, state.descending),
                                    onSort = { sort ->
                                        PayeeSort.entries.firstOrNull { it.key == sort.column }?.let { viewModel.setSort(it, sort.descending) }
                                    },
                                )
                                // Over the table, so it keeps the focus the search gives back to it.
                                if (!state.isLoading && state.rows.isEmpty()) {
                                    Box(Modifier.fillMaxSize().background(MonetaTheme.colors.surface)) {
                                        MtSectionEmpty("search_off", "Никого не нашлось", "")
                                    }
                                }
                            }
                            if (table.marked.isNotEmpty()) {
                                MarkedBar(table.marked.size, onMerge = { menu = PayeeMenu.Keep(table.marked, it) }, onClear = table::clearMarks)
                            }
                        }
                    },
                    card = { key ->
                        val row = byKey[key]
                        if (row != null) {
                            PayeeCard(
                                row = row,
                                renaming = renaming == key,
                                onClose = {
                                    renaming = null
                                    card.replace(null)
                                },
                                onMerge = { menu = PayeeMenu.Target(key, it) },
                                onDelete = { delete(key) },
                                onFailed = { scope.launch { snackbar.showSnackbar(it) } },
                            )
                        }
                    },
                    empty = { CardHint("Щёлкните по строке, чтобы переименовать получателя или объединить его с другим.") },
                )
            }
        }
        SectionMessages(snackbar, viewModel.messages, edits.notices)
    }
    val open = menu ?: return
    val entries: List<MtMenuEntry> = when (open) {
        is PayeeMenu.Row -> listOf(
            MtMenuEntry.Item("Переименовать", icon = "edit") {
                renaming = open.id
                card.show(open.id)
            },
            MtMenuEntry.Item("Объединить с…", icon = "call_merge") { menu = PayeeMenu.Target(open.id, open.anchor) },
            MtMenuEntry.Item("Удалить", icon = "delete", danger = true, enabled = byKey[open.id]?.deletable == true) { delete(open.id) },
        )
        is PayeeMenu.Target -> state.all.filter { it.key != open.from }.map { other ->
            MtMenuEntry.Item(other.name, trailing = other.operationCount.toString()) { merge(listOf(open.from), other.key) }
        }
        is PayeeMenu.Keep -> listOf<MtMenuEntry>(MtMenuEntry.Header("Какое имя оставить")) +
            state.all.filter { it.key in open.marked }.map { kept ->
                MtMenuEntry.Item(kept.name, trailing = kept.operationCount.toString()) { merge(open.marked - kept.key, kept.key) }
            }
    }
    // An item of a row may open the next menu: the one dismissed is then not this one.
    MtAnchoredMenu(
        open.anchor,
        entries,
        onDismiss = { if (menu === open) menu = null },
        searchHint = if (open is PayeeMenu.Target) SEARCH_HINT else null,
        width = 280.dp,
    )
}

@Composable
private fun MarkedBar(count: Int, onMerge: (Rect) -> Unit, onClear: () -> Unit) {
    val colors = MonetaTheme.colors
    var anchor by remember { mutableStateOf(Rect.Zero) }
    Row(
        Modifier.fillMaxWidth().background(colors.surfaceContainerHigh).padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Выбрано $count", style = MonetaTheme.typography.labelLarge, color = colors.onSurface)
        if (count < 2) {
            Text("отметьте второго", style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        } else {
            WideButton("Объединить…", { onMerge(anchor) }, Modifier.menuAnchor { anchor = it })
            WideIconButton("close", "Снять выделение", onClear)
        }
    }
}

/** [onLeave] gives the focus back to the table. */
@Composable
private fun Search(query: String, focus: FocusRequester, onQuery: (String) -> Unit, onLeave: (byEscape: Boolean) -> Unit) {
    val colors = MonetaTheme.colors
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val style = MonetaTheme.typography.bodyMedium
    Row(
        Modifier
            .width(280.dp)
            .height(denseHeight(34.dp))
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .border(2.dp, if (focused) colors.primary else Color.Transparent, shape)
            .padding(start = 10.dp, end = if (query.isEmpty()) 10.dp else 1.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon("search", size = 18.dp, tint = colors.onSurfaceVariant)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text(SEARCH_HINT, style = style, color = colors.onSurfaceVariant, maxLines = 1)
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent { event ->
                        val down = event.type == KeyEventType.KeyDown
                        when (event.key) {
                            Key.Escape -> {
                                if (down) onQuery("")
                                onLeave(down)
                                true
                            }
                            Key.Enter, Key.NumPadEnter -> {
                                if (down) onLeave(false)
                                true
                            }
                            else -> false
                        }
                    }
                    .semantics { contentDescription = SEARCH_HINT },
                singleLine = true,
                textStyle = style.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        if (query.isNotEmpty()) {
            WideIconButton("close", "Очистить", {
                onQuery("")
                focus.requestFocus()
            })
        }
    }
}

@Composable
private fun columns(state: PayeeTableState): List<MtTableColumn<PayeeRowUi>> {
    val primary = MonetaTheme.colors.primary
    val extended = MonetaTheme.extendedColors
    val size = LocalWindowLayout.current.size
    val halfYear = size == WideSize.Large || size == WideSize.ExtraLarge
    return remember(primary, extended, halfYear, state.query, state.today) {
        listOfNotNull(
            mtCheckColumn(primary),
            MtTableColumn("name", "Получатель", 180.dp, 1.2f, sortable = true) { row ->
                val visual = row.visual
                avatar(visual?.icon ?: "storefront", extended.category(visual?.color ?: CategoryColor.Graphite))
                text(row.name, highlight = state.query.trim())
            },
            MtTableColumn("category", "Обычная категория", 150.dp, 1f) { row -> text(row.category.orEmpty(), muted) },
            MtTableColumn("count", "Операций", 80.dp, end = true, sortable = true) { row -> text(row.operationCount.toString()) },
            if (halfYear) {
                MtTableColumn("spent", "За полгода", 100.dp, end = true) { row ->
                    row.spent?.let { text(formatAmount(it, AmountSign.None, wholeUnits = true)) }
                }
            } else {
                null
            },
            MtTableColumn("last", "Последняя", 90.dp, end = true, sortable = true) { row ->
                row.lastDate?.let { text(RuDates.dayMonthShort(it, state.today), muted) }
            },
        )
    }
}
