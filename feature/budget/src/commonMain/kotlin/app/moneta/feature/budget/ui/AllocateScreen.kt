package app.moneta.feature.budget.ui

import androidx.compose.ui.graphics.Color
import app.moneta.feature.budget.state.typedRows
import app.moneta.feature.budget.state.lastMonth
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.content.freeColors
import app.moneta.core.designsystem.content.FreeContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.moneta.core.designsystem.component.KeypadKey
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import app.moneta.core.designsystem.format.RuDates
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.Radius
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.Keypad
import app.moneta.core.designsystem.component.MtAdaptiveSheet
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.format.toInputAmountText
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.AllocateBulk
import app.moneta.feature.budget.state.AllocateDone
import app.moneta.feature.budget.state.AllocatePlan
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.core.designsystem.component.TreeLine
import app.moneta.feature.budget.state.AllocateGroupHeader
import app.moneta.feature.budget.state.AllocateRow
import app.moneta.feature.budget.state.AllocateUiState
import app.moneta.feature.budget.state.BudgetUiState
import kotlinx.datetime.YearMonth
import kotlin.uuid.Uuid

private val ROW_GAP = 12.dp
private val HEADER_HEIGHT = 64.dp
private val CHILD_INDENT = 42.dp
private val TREE_X = 31.dp
private const val FOCUS_ALPHA = 0.45f
private val LANDSCAPE_MAX_HEIGHT = 480.dp
private val LANDSCAPE_KEYPAD_WIDTH = 340.dp

private const val DISABLED_ALPHA = 0.38f

/** Room under the last row while a snackbar lies over the bottom of the list: enough for one of two lines. */
private val SNACKBAR_ROOM = 112.dp

/**
 * «Распределить»: every envelope of the month with the amount allocated to it, typed on the keypad and saved at
 * once. Focus, the typed expression and the open breakdown are kept across recreation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AllocateScreen(
    state: AllocateUiState.Ready,
    budget: BudgetUiState.Ready,
    initialFocus: CategoryId?,
    onSetAllocated: (CategoryId, Long) -> Unit,
    onPin: (CategoryId?) -> Unit,
    onClose: () -> Unit,
    onNewCategory: () -> Unit = {},
    /** The money of a group has no field here: its amount is changed over this screen, as any other. */
    onEditGroup: (CategoryId) -> Unit = {},
    initialKeypadShown: Boolean = true,
    onKeypadShown: (Boolean) -> Unit = {},
    onSetAll: (Map<CategoryId, Money>) -> Unit = {},
    /** Tells what a quick action did; true when the person asked to put it back. */
    onBulkDone: suspend (AllocatePlan) -> Boolean = { false },
    /** Over the bottom of the list: a snackbar there does not cover the keypad. */
    snackbarHost: @Composable BoxScope.() -> Unit = {},
    snackbarShown: Boolean = false,
) {
    // The money of a group has no field: its card changes it. Keys, quick actions and the focus go over these.
    val rows = state.typedRows()
    val digits = CurrencyMinorUnits.of(state.mainCurrency)
    val initialId = remember { AllocateEditor.resolveFocus(rows, initialFocus, 0) }
    var focusKey by rememberSaveable { mutableStateOf(initialId?.value?.toString()) }
    var text by rememberSaveable {
        mutableStateOf(rows.firstOrNull { it.categoryId == initialId }?.let { AllocateEditor.seed(it.allocated, digits) }.orEmpty())
    }
    // The field shows an amount already saved and nothing was pressed since the focus came: the first digit replaces it.
    var fresh by rememberSaveable { mutableStateOf(true) }
    var breakdownKey by rememberSaveable { mutableStateOf<String?>(null) }
    var lastIndex by rememberSaveable { mutableIntStateOf(0) }
    var typingBase by remember { mutableStateOf<AllocateRow?>(null) }
    val focused = focusKey?.let { CategoryId(Uuid.parse(it)) }
    val focusedRow = rows.firstOrNull { it.categoryId == focused }

    SideEffect {
        val index = rows.indexOfFirst { it.categoryId == focused }
        if (index >= 0) lastIndex = index
    }
    // The row under the focus must not leave the list, or the next keys would go to a neighbour.
    LaunchedEffect(focused) { onPin(focused) }
    // The budget holds another amount than the typed one (changed elsewhere): show it.
    LaunchedEffect(focusedRow?.allocated, focusedRow?.pending) {
        focusedRow?.let { AllocateEditor.reseed(text, it, digits) }?.let {
            text = it
            fresh = true
        }
    }
    fun focus(id: CategoryId?) {
        typingBase = null
        focusKey = id?.value?.toString()
        text = rows.firstOrNull { it.categoryId == id }?.let { AllocateEditor.seed(it.allocated, digits) }.orEmpty()
        fresh = true
    }
    LaunchedEffect(rows.map { it.categoryId }) {
        val resolved = AllocateEditor.resolveFocus(rows, focused, lastIndex)
        if (resolved != focused) focus(resolved)
    }
    val currentRows by rememberUpdatedState(rows)
    // The focus read from the state, not the composition: Enter and a digit may come within one frame.
    fun focusNow(): CategoryId? = focusKey?.let { CategoryId(Uuid.parse(it)) }
    fun commit(newText: String) {
        val id = focusNow()
        if (typingBase == null) typingBase = currentRows.firstOrNull { it.categoryId == id }
        text = newText
        fresh = false
        if (id == null) return
        AllocateEditor.valueToSave(newText, digits)?.let { onSetAllocated(id, it) }
    }

    val scope = rememberCoroutineScope()
    fun setAll(values: Map<CategoryId, Money>) {
        if (values.isEmpty()) return
        onSetAll(values)
        typingBase = null
        // The focused field holds its own text: a quick action must not be overwritten by the next key. The focus is
        // read now: «Вернуть» comes seconds later, maybe on another row.
        values[focusNow()]?.let {
            text = AllocateEditor.seed(it, digits)
            fresh = true
        }
    }
    fun runBulk(plan: AllocatePlan) {
        setAll(plan.after)
        scope.launch { if (onBulkDone(plan)) setAll(AllocateBulk.undo(plan, currentRows)) }
    }
    val monthName = RuDates.prepositional(state.previousMonth)
    val shownRows = AllocateBulk.shownRows(rows, typingBase)
    val bulk = @Composable {
        val lastMonthChip = AllocateBulk.lastMonthState(shownRows, rows, state.mainCurrency, monthName)
        val coverChip = AllocateBulk.coverState(shownRows, rows, state.mainCurrency)
        if (lastMonthChip != null || coverChip != null) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.space4, vertical = Spacing.space1),
                horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
            ) {
                if (lastMonthChip != null) {
                    MtFilterChip(
                        lastMonthChip.label,
                        selected = false,
                        onClick = { if (lastMonthChip.enabled) runBulk(AllocateBulk.lastMonth(rows, state.mainCurrency)) },
                        modifier = Modifier.alpha(if (lastMonthChip.enabled) 1f else DISABLED_ALPHA),
                    )
                }
                if (coverChip != null) {
                    MtFilterChip(
                        coverChip.label,
                        selected = false,
                        // A pending amount of a group, out of these rows, may cover its subcategories too.
                        onClick = { if (coverChip.enabled && AllocateBulk.canCover(state.rows)) runBulk(AllocateBulk.coverAll(rows, state.free)) },
                        modifier = Modifier.alpha(if (coverChip.enabled) 1f else DISABLED_ALPHA),
                    )
                }
            }
        }
    }

    val listState = rememberLazyListState()
    val items = state.items
    var keypadShown by rememberSaveable { mutableStateOf(initialKeypadShown) }
    LaunchedEffect(keypadShown) { onKeypadShown(keypadShown) }
    // The keypad coming back shrinks the list: the focused row must stay in view then too.
    LaunchedEffect(focused, keypadShown) {
        val index = items.indexOfFirst { it is AllocateRow && it.categoryId == focused }
        if (index < 0) return@LaunchedEffect
        withFrameNanos { }
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index }
        val visible = item != null && item.offset >= 0 && item.offset + item.size <= info.viewportEndOffset - info.afterContentPadding
        if (!visible) listState.animateScrollToItem((index - 2).coerceAtLeast(0))
    }

    // Dragging the list by hand hides the keypad; the programmatic scroll to the focused row does not count.
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) keypadShown = false }
    val isLast = AllocateEditor.isLast(rows, focused)
    fun onDone() {
        when (val action = AllocateEditor.done(currentRows, focusNow())) {
            is AllocateDone.Next -> focus(action.id)
            AllocateDone.HideKeypad -> keypadShown = false
        }
    }
    val onKey = { key: KeypadKey -> commit(AllocateEditor.press(text, key, fresh, digits)) }
    val onClear = { commit("") }

    val list = @Composable { modifier: Modifier ->
        LazyColumn(modifier, state = listState, contentPadding = PaddingValues(top = Spacing.space1, bottom = Spacing.space2 + if (snackbarShown) SNACKBAR_ROOM else 0.dp)) {
            val typed = rows.mapTo(mutableSetOf()) { it.categoryId }
            items.forEach { entry ->
                when (entry) {
                    is AllocateGroupHeader -> item(key = "group-${entry.categoryId.value}") {
                        AllocateGroupRow(entry.name, entry.visual, AllocateEditor.groupCaption(entry.total, null), over = false) {
                            breakdownKey = entry.categoryId.value.toString()
                        }
                    }
                    is AllocateRow -> item(key = "row-${entry.categoryId.value}") {
                        if (entry.categoryId !in typed) {
                            AllocateGroupRow(
                                entry.name,
                                entry.visual,
                                AllocateEditor.groupCaption(entry.groupTotal ?: entry.allocated, entry.heldOverspending),
                                over = entry.heldOverspending != null,
                            ) { breakdownKey = entry.categoryId.value.toString() }
                            return@item
                        }
                        val isFocused = entry.categoryId == focused
                        val shown = if (isFocused) text else AllocateEditor.seed(entry.allocated, digits)
                        AllocateRowItem(
                            row = entry,
                            previousMonth = state.previousMonth,
                            amountText = toInputAmountText(AmountExpression(shown, digits).display()),
                            amountIsZero = shown.isEmpty(),
                            focused = isFocused,
                            onFocus = {
                                keypadShown = true
                                if (!isFocused) focus(entry.categoryId)
                            },
                            onOpen = { breakdownKey = entry.categoryId.value.toString() },
                            onLastMonth = { commit(AllocateEditor.lastMonthText(entry)) },
                            onLastSpent = { commit(AllocateEditor.lastSpentText(entry)) },
                            onCover = { AllocateEditor.coverAmount(entry)?.let { commit(AllocateEditor.coverText(text, it)) } },
                        )
                    }
                }
            }
            item(key = "new-category") { NewCategoryRow(onNewCategory) }
        }
    }
    val keypad = @Composable {
        Keypad(
            onKey = onKey,
            onDone = ::onDone,
            onClear = onClear,
            doneContentDescription = if (isLast) "Готово, скрыть клавиатуру" else "Следующий конверт",
            doneIcon = if (isLast) "check" else "arrow_downward",
        )
    }

    // A phone on its side has no height for the list above the keypad: the keypad moves to the right, as in the
    // operation entry. Decided by the window, not by the space left, so the layout does not jump.
    val window = LocalWindowInfo.current.containerSize
    val windowHeight = with(LocalDensity.current) { window.height.toDp() }
    val breakdownId = breakdownKey?.let { CategoryId(Uuid.parse(it)) }
    if (window.width > window.height && windowHeight < LANDSCAPE_MAX_HEIGHT) {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                AllocateHeader(state.month, onClose)
                AllocateFreeCard(state.free)
                bulk()
                Box(Modifier.weight(1f)) {
                    list(Modifier.fillMaxSize())
                    snackbarHost()
                }
            }
            if (keypadShown) Box(
                Modifier
                    .width(LANDSCAPE_KEYPAD_WIDTH)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = Radius.xl, bottomStart = Radius.xl))
                    .background(MonetaTheme.colors.surfaceContainerLow)
                    .padding(Spacing.space3),
                contentAlignment = Alignment.Center,
            ) { keypad() }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            AllocateHeader(state.month, onClose)
            AllocateFreeCard(state.free)
            bulk()
            Box(Modifier.weight(1f)) {
                list(Modifier.fillMaxSize())
                snackbarHost()
            }
            if (keypadShown) Box(
                Modifier
                    .fillMaxWidth()
                    .clip(MtShapes.sheet)
                    .background(MonetaTheme.colors.surfaceContainerLow)
                    .padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space2, bottom = Spacing.space4),
            ) { keypad() }
        }
    }

    if (breakdownId != null) {
        MtAdaptiveSheet(onDismissRequest = { breakdownKey = null }, showDragHandle = false) {
            DetailsSheet(
                state = budget,
                categoryId = breakdownId,
                // The rows of this screen edit; the month is not the current one of the clock, and no button asks for it.
                current = budget.month,
                list = rememberLazyListState(),
                onAction = null,
                onOpen = { breakdownKey = it.value.toString() },
                onEditGroup = { onEditGroup(breakdownId) },
            )
        }
    }
}

@Composable
internal fun AllocateHeader(month: YearMonth, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = HEADER_HEIGHT).padding(start = Spacing.space1, end = Spacing.space4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        IconButton(onClick = onClose) {
            MtIcon("arrow_back", tint = MonetaTheme.colors.onSurface, contentDescription = "Назад к бюджету")
        }
        Text(
            "Распределить",
            style = MonetaTheme.roles.nav,
            color = MonetaTheme.colors.onSurface,
            softWrap = false,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Text(RuDates.title(month), style = MonetaTheme.roles.label, color = MonetaTheme.colors.onSurfaceVariant, maxLines = 1)
    }
}

/** «Свободно для распределения» of the screen: a figure without an arrow or a button, it only reports. */
@Composable
private fun AllocateFreeCard(free: Money) {
    FreeContent(
        free,
        stacked = LocalDensity.current.fontScale >= 1.5f,
        onAmount = null,
        modifier = Modifier
            .padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space1)
            .clip(MtShapes.lg)
            .background(freeColors(free).first)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space3),
    )
}

/** A group whose money has no field here: its name opens the card. */
@Composable
private fun AllocateGroupRow(name: String, visual: CategoryVisual, caption: String, over: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Открыть конверт $name", role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = Spacing.space4, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(ROW_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryAvatar(visual.icon, visual.color, size = 32.dp, iconSize = 18.dp)
        EnvelopeName(name, caption, over, Modifier.weight(1f), arrow = true, strong = true, stacked = LocalDensity.current.fontScale >= 1.5f)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AllocateRowItem(
    row: AllocateRow,
    previousMonth: YearMonth,
    amountText: String,
    amountIsZero: Boolean,
    focused: Boolean,
    onFocus: () -> Unit,
    onOpen: () -> Unit,
    onLastMonth: () -> Unit,
    onLastSpent: () -> Unit,
    onCover: () -> Unit,
) {
    val colors = MonetaTheme.colors
    val stacked = LocalDensity.current.fontScale >= 1.5f
    val lineColor = colors.outlineVariant
    val tree = row.treeLine
    val indent = if (tree == null) 0.dp else CHILD_INDENT
    val treeLine = if (tree == null) {
        Modifier
    } else {
        Modifier.drawBehind {
            val x = TREE_X.toPx()
            drawLine(lineColor, Offset(x, 0f), Offset(x, if (tree == TreeLine.Last) size.height / 2 else size.height), strokeWidth = 1.dp.toPx())
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(if (focused) colors.secondaryContainer.copy(alpha = FOCUS_ALPHA) else Color.Transparent)
                .then(treeLine)
                .heightIn(min = 56.dp)
                .padding(start = Spacing.space4 + indent, end = Spacing.space4, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(ROW_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val uncategorized = row.categoryId == CategoryId.UNCATEGORIZED
            CategoryAvatar(
                icon = if (uncategorized) "block" else row.visual.icon,
                color = if (uncategorized) CategoryColor.Graphite else row.visual.color,
                size = 32.dp,
                iconSize = 18.dp,
            )
            EnvelopeName(
                row.name,
                AllocateEditor.caption(row),
                AllocateEditor.captionIsOver(row),
                Modifier
                    .weight(1f)
                    .clip(MtShapes.xs)
                    .clickable(onClickLabel = "Открыть конверт ${row.name}", role = Role.Button, onClick = onOpen),
                arrow = true,
                stacked = stacked,
            )
            EnvelopeField(amountText, amountIsZero, focused, onClick = onFocus)
        }
        if (focused) {
            val lastMonth = AllocateEditor.lastMonthChip(row, previousMonth)
            val lastSpent = AllocateEditor.lastSpentChip(row, previousMonth)
            val cover = AllocateEditor.coverChip(row)
            if (lastMonth != null || lastSpent != null || cover != null) {
                // Between two rows of a group the line goes on past the chips.
                val past = tree == TreeLine.Middle
                FlowRow(
                    Modifier
                        .fillMaxWidth()
                        .then(if (past) treeLine else Modifier)
                        .padding(start = Spacing.space4 + if (past) indent else 0.dp, end = Spacing.space4, top = Spacing.space1),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
                    verticalArrangement = Arrangement.spacedBy(Spacing.space1),
                ) {
                    if (lastMonth != null) MtFilterChip(lastMonth, selected = false, onClick = onLastMonth)
                    if (lastSpent != null) MtFilterChip(lastSpent, selected = false, onClick = onLastSpent)
                    if (cover != null) MtFilterChip(cover, selected = false, onClick = onCover)
                }
            }
        }
    }
}
