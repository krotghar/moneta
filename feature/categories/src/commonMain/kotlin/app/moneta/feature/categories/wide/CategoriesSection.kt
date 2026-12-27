package app.moneta.feature.categories.wide

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtCardLayout
import app.moneta.core.designsystem.component.MtCardState
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtOrdinaryKeys
import app.moneta.core.designsystem.component.MtSectionEmpty
import app.moneta.core.designsystem.component.MtSectionHeaderSlot
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.menuAnchor
import app.moneta.core.designsystem.component.rememberMtCardState
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.mapping.tagColorOf
import app.moneta.core.designsystem.table.MtRowKind
import app.moneta.core.designsystem.table.MtTable
import app.moneta.core.designsystem.table.MtTableColumn
import app.moneta.core.designsystem.table.MtTableGesture
import app.moneta.core.designsystem.table.rememberMtTableState
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.tag.TagId
import app.moneta.core.navigation.CategoryEditorRoute
import app.moneta.feature.categories.logic.DirectoryRow
import app.moneta.feature.categories.logic.DirectoryRows
import app.moneta.feature.categories.state.DirectoryEdits
import app.moneta.feature.categories.state.DirectoryState
import app.moneta.feature.categories.state.DirectoryViewModel
import app.moneta.feature.categories.ui.recurringArchiveWarning
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import kotlin.uuid.Uuid

private const val HINT = "Щёлкните по строке, чтобы переименовать, сменить иконку или убрать в архив."

/** What the card shows, kept as a string: a view (its value is the row key) or a form. */
private object Card {
    const val NEW_TAG = "nt"

    fun edit(rowKey: String) = "e$rowKey"

    fun newCategory(parent: CategoryId?, kind: CategoryKind) = "nc:${parent?.value ?: "-"}:${kind.name}"

    fun rowKey(card: String): String? = when {
        card.startsWith("c:") || card.startsWith("t:") -> card
        card.startsWith("e") -> card.drop(1)
        else -> null
    }

    fun categoryId(rowKey: String) = CategoryId(Uuid.parse(rowKey.drop(2)))

    fun tagId(rowKey: String) = TagId(Uuid.parse(rowKey.drop(2)))

    val saver = Saver<String?, String>(save = { it.orEmpty() }, restore = { it.ifEmpty { null } })
}

/**
 * Categories and tags of a wide window. With [start] the form of that category is open from the beginning, and closing
 * the card calls [onStartClosed].
 */
@Composable
fun CategoriesSection(header: MtSectionHeaderSlot, start: CategoryEditorRoute? = null, onStartClosed: () -> Unit = {}) {
    val viewModel = koinViewModel<DirectoryViewModel>()
    val edits = koinInject<DirectoryEdits>()
    val state by viewModel.state.collectAsState()
    val card = rememberMtCardState(
        Card.saver,
        initial = start?.let { route -> route.categoryId?.let { Card.edit("c:$it") } ?: Card.newCategory(null, CategoryKind.EXPENSE) },
    )
    if (start != null) CloseStart(card, onStartClosed)
    val table = rememberMtTableState<String>()
    val snackbar = remember { SnackbarHostState() }
    var archiving by rememberSaveable { mutableStateOf<String?>(null) }
    val shownKey = card.shown?.let(Card::rowKey)
    LaunchedEffect(shownKey, state.rows) { shownKey?.let(table::select) }
    CloseGone(card, state)
    val overlays = LocalWindowLayout.current.size?.cardOverlays == true
    fun newCategory() = card.show(Card.newCategory(null, CategoryKind.EXPENSE))

    Box(Modifier.fillMaxSize()) {
        if (!state.isLoading && state.items.isEmpty() && card.shown == null) {
            Column(Modifier.fillMaxSize()) {
                header { AddButton(card, state) }
                MtSectionEmpty("category", "Справочники пусты", "Категории и метки можно завести здесь или на телефоне.") {
                    WideButton("Категория", ::newCategory, icon = "add")
                }
            }
        } else {
            MtCardLayout(
                state = card,
                main = {
                    Column(Modifier.fillMaxSize()) {
                        header { AddButton(card, state) }
                        MtTable(
                            rows = state.rows,
                            key = { it.key },
                            columns = columns(state),
                            state = table,
                            rowDescription = ::description,
                            kind = { if (it.isGroup) MtRowKind.Group else MtRowKind.Row },
                            onCurrent = { key -> if (!overlays && key in state.items) card.show(key) },
                            onHit = { hit ->
                                if (hit.gesture != MtTableGesture.Menu) {
                                    if (hit.key == DirectoryRows.ARCHIVE_KEY) {
                                        viewModel.toggleArchive()
                                    } else if (hit.key in state.items) {
                                        card.show(hit.key)
                                    }
                                }
                            },
                        )
                    }
                },
                card = { shown ->
                    SectionCard(shown, state, viewModel, card, fromStart = start != null, onArchive = { archiving = it })
                },
                empty = { CardHint(HINT) },
            )
        }
        SectionMessages(snackbar, viewModel.messages, edits.notices)
    }
    archiving?.let { key ->
        val id = Card.categoryId(key)
        val count = state.recurringCounts[id] ?: 0
        MtOrdinaryKeys()
        AlertDialog(
            onDismissRequest = { archiving = null },
            title = { Text("Отправить в архив?") },
            text = {
                Text(
                    "Категория скроется из выбора, операции останутся. Деньги конверта вернутся в «Свободно», сами обратно они не придут." +
                        if (count > 0) "\n\n" + recurringArchiveWarning(count) else "",
                )
            },
            confirmButton = {
                MtButton("В архив", {
                    archiving = null
                    viewModel.archive(id)
                }, variant = ButtonVariant.Text)
            },
            dismissButton = { MtButton("Отмена", { archiving = null }, variant = ButtonVariant.Text) },
        )
    }
}

/** The screen opened for one form leaves with its card, and only while it is the screen shown. */
@Composable
private fun CloseStart(card: MtCardState<String>, onStartClosed: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val close by rememberUpdatedState(onStartClosed)
    val closed = card.shown == null
    LaunchedEffect(closed, owner) {
        if (closed) {
            var left = false
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (!left) {
                    left = true
                    close()
                }
            }
        }
    }
}

/** Closes the card of a record that was there and is gone, deleted here or on another device. */
@Composable
private fun CloseGone(card: MtCardState<String>, state: DirectoryState) {
    var seen by remember { mutableStateOf<String?>(null) }
    val key = card.shown?.let(Card::rowKey)
    LaunchedEffect(key, state.items) {
        if (key == null) return@LaunchedEffect
        if (key in state.items) seen = key else if (seen == key && !state.isLoading) card.replace(null)
    }
}

@Composable
private fun AddButton(card: MtCardState<String>, state: DirectoryState) {
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var open by remember { mutableStateOf(false) }
    WideButton("Добавить", { open = true }, Modifier.menuAnchor { anchor = it }, icon = "add")
    if (!open) return
    val selected = card.shown?.let(Card::rowKey)?.let(state.items::get) as? DirectoryRow.CategoryItem
    val group = selected?.category?.takeUnless { it.archived }?.let { category ->
        category.parentId?.let { id -> state.categories.firstOrNull { it.category.id == id }?.category } ?: category
    }
    val entries = buildList {
        add(MtMenuEntry.Item("Категория", icon = "category") { card.show(Card.newCategory(null, CategoryKind.EXPENSE)) })
        if (group != null) {
            val kind = if (group.kind == CategoryKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
            add(MtMenuEntry.Item("Подкатегория", icon = "subdirectory_arrow_right") { card.show(Card.newCategory(group.id, kind)) })
        }
        add(MtMenuEntry.Item("Метка", icon = "sell") { card.show(Card.NEW_TAG) })
    }
    MtAnchoredMenu(anchor, entries, { open = false })
}

@Composable
private fun SectionCard(
    shown: String,
    state: DirectoryState,
    viewModel: DirectoryViewModel,
    card: MtCardState<String>,
    fromStart: Boolean,
    onArchive: (String) -> Unit,
) {
    // A form opened by the route has nothing to go back to: closing it leaves the screen.
    fun after(view: String) = card.replace(view.takeUnless { fromStart })
    val key = Card.rowKey(shown)
    val item = key?.let(state.items::get)
    when {
        shown == Card.NEW_TAG -> TagFormCard(null, { after("t:${it.value}") }, { card.replace(null) })
        shown.startsWith("nc:") -> {
            val (_, parent, kind) = shown.split(":")
            val target = CategoryTarget(null, parent.takeUnless { it == "-" }?.let { CategoryId(Uuid.parse(it)) }, CategoryKind.valueOf(kind))
            CategoryFormCard(target, { after("c:${it.value}") }, { card.replace(null) })
        }
        shown.startsWith("et:") -> TagFormCard(Card.tagId(key!!), { after(key) }, { after(key) })
        shown.startsWith("ec:") -> {
            val category = item as? DirectoryRow.CategoryItem
            CategoryFormCard(
                CategoryTarget(Card.categoryId(key!!)),
                onSaved = { after(key) },
                onClosed = { after(key) },
                idleActions = category?.let {
                    {
                        val id = it.category.id
                        when {
                            it.category.archived -> WideButton("Вернуть из архива", {
                                viewModel.unarchive(id)
                                after(key)
                            }, style = WideButtonStyle.Outlined)
                            state.canDelete(it) -> WideButton("Удалить", { viewModel.deleteCategory(id) }, style = WideButtonStyle.Outlined)
                            else -> WideButton("В архив", { onArchive(key) }, style = WideButtonStyle.Outlined)
                        }
                    }
                },
            )
        }
        item is DirectoryRow.CategoryItem -> CategoryCard(
            item = item,
            parentName = item.category.parentId?.let { id -> state.categories.firstOrNull { it.category.id == id }?.category?.name },
            today = state.today,
            canDelete = state.canDelete(item),
            onClose = card::close,
            onEdit = { card.show(Card.edit(shown)) },
            onDelete = { viewModel.deleteCategory(item.category.id) },
            onArchive = { onArchive(shown) },
            onUnarchive = { viewModel.unarchive(item.category.id) },
        )
        item is DirectoryRow.TagItem -> TagCard(
            item = item,
            onClose = card::close,
            onEdit = { card.show(Card.edit(shown)) },
            onSetHidden = { viewModel.setTagHidden(item.tag.id, it) },
            onDelete = { viewModel.deleteTag(item.tag.id) },
        )
    }
}

private fun description(row: DirectoryRow): String = when (row) {
    is DirectoryRow.Header -> row.title
    is DirectoryRow.CategoryItem -> "${row.category.name}, ${row.kindText}"
    is DirectoryRow.TagItem -> "${row.tag.name}, ${row.kindText}"
}

@Composable
private fun columns(state: DirectoryState): List<MtTableColumn<DirectoryRow>> {
    val extended = MonetaTheme.extendedColors
    val today = state.today
    val month = today?.let { RuDates.dayMonthShort(it).substringAfter(' ') }
    return remember(extended, today) {
        listOf(
            MtTableColumn("name", "Название", 200.dp, 1.6f) { row ->
                when (row) {
                    is DirectoryRow.Header -> {
                        if (row.open != null) icon(if (row.open) "expand_more" else "chevron_right")
                        text(row.title)
                    }
                    is DirectoryRow.CategoryItem -> {
                        // The indent of a subcategory: 28 before the circle, with the gap between the parts.
                        if (row.isSubcategory) icon(" ", Color.Transparent, 21.dp)
                        avatar(row.visual.icon, extended.category(row.visual.color))
                        text(row.category.name, if (row.category.archived) muted else content)
                    }
                    is DirectoryRow.TagItem -> tag(row.tag.name, if (row.tag.archived) muted else extended.tag(tagColorOf(row.tag.id)))
                }
            },
            MtTableColumn("kind", "Вид", 90.dp) { row ->
                when (row) {
                    is DirectoryRow.CategoryItem -> text(row.kindText, muted)
                    is DirectoryRow.TagItem -> text(row.kindText, muted)
                    is DirectoryRow.Header -> Unit
                }
            },
            MtTableColumn("count", "Операций", 90.dp, end = true) { row ->
                when (row) {
                    is DirectoryRow.CategoryItem -> text(row.operationCount.toString())
                    is DirectoryRow.TagItem -> text(row.operationCount.toString())
                    is DirectoryRow.Header -> Unit
                }
            },
            MtTableColumn("last", "Последняя", 110.dp, end = true) { row ->
                val date = when (row) {
                    is DirectoryRow.CategoryItem -> row.lastDate
                    is DirectoryRow.TagItem -> row.lastDate
                    is DirectoryRow.Header -> null
                }
                if (date != null) text(RuDates.dayMonthShort(date, today), muted)
            },
            MtTableColumn("budget", if (month == null) "В бюджете" else "В бюджете, $month", 110.dp, end = true) { row ->
                val allocated = (row as? DirectoryRow.CategoryItem)?.allocated
                if (allocated != null) text(formatAmount(allocated, AmountSign.Auto))
            },
        )
    }
}
