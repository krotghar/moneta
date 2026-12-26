package app.moneta.feature.budget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.moneta.core.designsystem.component.KeypadKey
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.withFrameNanos
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.Keypad
import app.moneta.core.designsystem.component.MtAdaptiveSheet
import app.moneta.core.designsystem.component.MtLeaveQuestion
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.component.keypadHardwareKeys
import app.moneta.core.designsystem.component.rememberKeypadFocus
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.toInputAmountText
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.AllocateBulk
import app.moneta.feature.budget.state.AllocateDone
import app.moneta.feature.budget.state.AllocatePlan
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.core.designsystem.component.TreeLine
import app.moneta.feature.budget.state.AllocateGroupHeader
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.AllocateRow
import app.moneta.feature.budget.state.AllocateUiState
import app.moneta.feature.budget.state.BudgetUiState
import kotlinx.datetime.YearMonth
import kotlin.uuid.Uuid

private val ROW_GAP = 10.dp
private val LANDSCAPE_MAX_HEIGHT = 480.dp
private val LANDSCAPE_KEYPAD_WIDTH = 340.dp

/** The column of the keypad and the breakdown on a wide window. */
private val WIDE_SIDE_WIDTH = 400.dp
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
    initialKeypadShown: Boolean = true,
    onKeypadShown: (Boolean) -> Unit = {},
    onSetAll: (Map<CategoryId, Money>) -> Unit = {},
    /** Tells what a quick action did; true when the person asked to put it back. */
    onBulkDone: suspend (AllocatePlan) -> Boolean = { false },
    /** Over the bottom of the list: a snackbar there does not cover the keypad. */
    snackbarHost: @Composable BoxScope.() -> Unit = {},
    snackbarShown: Boolean = false,
) {
    val wide = isWideLayout()
    val rows = state.rows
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
        // Wide: the breakdown beside the keypad follows the focus.
        if (wide) breakdownKey = null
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
                        leadingIcon = "history",
                    )
                }
                if (coverChip != null) {
                    MtFilterChip(
                        coverChip.label,
                        selected = false,
                        onClick = { if (coverChip.enabled && AllocateBulk.canCover(rows)) runBulk(AllocateBulk.coverAll(rows, state.free)) },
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
    LaunchedEffect(dragged) { if (dragged && !wide) keypadShown = false }
    val isLast = AllocateEditor.isLast(rows, focused)
    fun onDone() {
        when (val action = AllocateEditor.done(currentRows, focusNow())) {
            is AllocateDone.Next -> focus(action.id)
            // Wide: the keypad is always shown, and hiding it here would leave it hidden on a narrow window.
            AllocateDone.HideKeypad -> if (!wide) keypadShown = false
        }
    }
    val onKey = { key: KeypadKey -> commit(AllocateEditor.press(text, key, fresh, digits)) }
    val onClear = { commit("") }

    val list = @Composable { modifier: Modifier ->
        LazyColumn(modifier, state = listState, contentPadding = PaddingValues(top = Spacing.space1, bottom = Spacing.space2 + if (snackbarShown) SNACKBAR_ROOM else 0.dp)) {
            items.forEach { entry ->
                when (entry) {
                    is AllocateGroupHeader -> item(key = "group-${entry.categoryId.value}") {
                        AllocateGroupTitle(entry, onClick = { breakdownKey = entry.categoryId.value.toString() })
                    }
                    is AllocateRow -> item(key = "row-${entry.categoryId.value}") {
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
                            onOpen = {
                                if (wide) {
                                    if (!isFocused) focus(entry.categoryId)
                                    breakdownKey = null
                                } else {
                                    breakdownKey = entry.categoryId.value.toString()
                                }
                            },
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
            doneContentDescription = when {
                !isLast -> "Следующий конверт"
                wide -> "Готово"
                else -> "Готово, скрыть клавиатуру"
            },
            doneIcon = if (isLast) "check" else "arrow_downward",
        )
    }

    // A phone on its side has no height for the list above the keypad: the keypad moves to the right, as in the
    // operation entry. Decided by the window, not by the space left, so the layout does not jump.
    val keys = rememberKeypadFocus()
    val hardwareKeys = Modifier.keypadHardwareKeys(
        keys,
        onKey = onKey,
        onDone = ::onDone,
        onClear = onClear,
        onDismiss = onClose,
    )
    // To the shell «Распределить» is an open editor: a digit of an amount must not switch the section.
    MtLeaveQuestion(dirty = false, onDiscard = {})
    // Opening a breakdown takes the focus away from the amounts.
    LaunchedEffect(breakdownKey) {
        withFrameNanos {}
        keys.requestFocus()
    }
    val window = LocalWindowInfo.current.containerSize
    val windowHeight = with(LocalDensity.current) { window.height.toDp() }
    val breakdownId = breakdownKey?.let { CategoryId(Uuid.parse(it)) }
    // A breakdown chosen in the wide column is not a sheet: narrowing the window must not pop it up.
    var breakdownInColumn by rememberSaveable { mutableStateOf(wide) }
    LaunchedEffect(wide) {
        if (!wide && breakdownInColumn) breakdownKey = null
        breakdownInColumn = wide
    }
    if (wide) {
        // The list at the left; the keypad and the breakdown of the focused envelope (or the group tapped) at the right.
        Row(Modifier.fillMaxSize().then(hardwareKeys)) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                AllocateHeader(state.month, onClose)
                AllocateFreeCard(state.free)
                bulk()
                Box(Modifier.weight(1f)) {
                    list(Modifier.fillMaxSize())
                    snackbarHost()
                }
            }
            VerticalDivider(color = MonetaTheme.colors.outlineVariant)
            Column(Modifier.width(WIDE_SIDE_WIDTH).fillMaxHeight().background(MonetaTheme.colors.surfaceContainerLow)) {
                Box(Modifier.padding(Spacing.space3)) { keypad() }
                HorizontalDivider(color = MonetaTheme.colors.outlineVariant)
                val shown = breakdownId ?: focused
                if (shown != null) {
                    Box(Modifier.weight(1f)) {
                        key(shown) {
                            EnvelopeSheet(state = budget, categoryId = shown, onEdit = null, onOpen = { breakdownKey = it.value.toString() })
                        }
                    }
                }
            }
        }
    } else if (window.width > window.height && windowHeight < LANDSCAPE_MAX_HEIGHT) {
        Row(Modifier.fillMaxSize().then(hardwareKeys)) {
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
        Column(Modifier.fillMaxSize().then(hardwareKeys)) {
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

    val opened = breakdownId?.takeIf { !wide && !breakdownInColumn }
    if (opened != null) {
        MtAdaptiveSheet(onDismissRequest = { breakdownKey = null }, showDragHandle = false) {
            EnvelopeSheet(
                state = budget,
                categoryId = opened,
                onEdit = null,
                onOpen = { breakdownKey = it.value.toString() },
            )
        }
    }
}

@Composable
private fun AllocateHeader(month: YearMonth, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = Spacing.space1, end = Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        IconButton(onClick = onClose) {
            MtIcon("arrow_back", tint = MonetaTheme.colors.onSurface, contentDescription = "Назад к бюджету")
        }
        Text(
            "Распределить",
            style = MonetaTheme.typography.titleLarge,
            color = MonetaTheme.colors.onSurface,
            softWrap = false,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        MonthChip(RuDates.title(month))
    }
}

/** «Свободно для распределения» of the screen: a figure without an arrow or a button, it only reports. */
@Composable
private fun AllocateFreeCard(free: Money) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    val (container, content) = when {
        free.amountMinor > 0 -> extended.budgetOkContainer to extended.onBudgetOkContainer
        free.amountMinor == 0L -> colors.surfaceContainerLow to colors.onSurface
        else -> colors.errorContainer to colors.onErrorContainer
    }
    Box(Modifier.padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space1)) {
        Column(
            Modifier.fillMaxWidth().clip(MtShapes.lg).background(container).padding(horizontal = Spacing.space4, vertical = Spacing.space3),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val labelStyle = MonetaTheme.typography.labelMedium
            Text(
                if (free.amountMinor < 0) "Распределено больше, чем есть" else "Свободно для распределения",
                style = labelStyle,
                color = content,
            )
            Text(
                withCurrencyGlyphs(formatAmount(free, AmountSign.Auto)),
                style = MonetaTheme.amountTypography.large.copy(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
                color = content,
                softWrap = false,
                maxLines = 1,
            )
            if (free.amountMinor < 0) {
                Text(
                    "Уменьшите суммы в конвертах.",
                    style = MonetaTheme.typography.bodySmall,
                    color = content,
                )
            }
        }
    }
}

/** Read-only title of a group whose parent has no row: avatar, name with an arrow (opens the breakdown) and the sum allocated in the group. */
@Composable
private fun AllocateGroupTitle(header: AllocateGroupHeader, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Открыть конверт ${header.name}", role = Role.Button, onClick = onClick)
            .padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space3, bottom = Spacing.space1),
        horizontalArrangement = Arrangement.spacedBy(ROW_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryAvatar(header.visual.icon, header.visual.color, size = 32.dp, iconSize = 18.dp)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                header.name,
                style = MonetaTheme.typography.titleSmall,
                color = MonetaTheme.colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            MtIcon("chevron_right", size = 18.dp, tint = MonetaTheme.colors.onSurfaceVariant)
        }
        Text(
            withCurrencyGlyphs("всего ${formatAmount(header.total, AmountSign.None, wholeUnits = true)}"),
            style = MonetaTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MonetaTheme.colors.onSurfaceVariant,
            softWrap = false,
            maxLines = 1,
        )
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
    val container = if (focused) {
        Modifier
            .padding(horizontal = Spacing.space2, vertical = 2.dp)
            .clip(MtShapes.lg)
            .background(colors.surfaceContainerLow)
            .padding(Spacing.space2)
    } else {
        Modifier.padding(horizontal = Spacing.space4, vertical = 6.dp)
    }
    val lineColor = colors.outlineVariant
    val tree = row.treeLine
    Column(
        Modifier
            .fillMaxWidth()
            .then(
                if (tree == null) {
                    Modifier
                } else {
                    Modifier.drawBehind {
                        val x = 31.dp.toPx()
                        drawLine(lineColor, Offset(x, 0f), Offset(x, if (tree == TreeLine.Last) size.height / 2 else size.height), strokeWidth = 1.dp.toPx())
                    }.padding(start = 42.dp)
                },
            )
            .then(container),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (focused) 44.dp else 48.dp),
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
            Column(
                Modifier
                    .weight(1f)
                    .clip(MtShapes.xs)
                    .clickable(onClickLabel = "Открыть конверт ${row.name}", role = Role.Button, onClick = onOpen),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        row.name,
                        style = MonetaTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Normal, lineHeight = 22.sp),
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    MtIcon("chevron_right", size = 18.dp, tint = colors.onSurfaceVariant)
                }
                Text(
                    withCurrencyGlyphs(AllocateEditor.caption(row)),
                    style = MonetaTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = if (AllocateEditor.captionIsOver(row)) MonetaTheme.extendedColors.budgetOver else colors.onSurfaceVariant,
                    softWrap = false,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AllocatePill(amountText, amountIsZero, focused, onFocus)
        }
        if (focused) {
            val lastMonth = AllocateEditor.lastMonthChip(row, previousMonth)
            val lastSpent = AllocateEditor.lastSpentChip(row, previousMonth)
            val cover = AllocateEditor.coverChip(row)
            if (lastMonth != null || lastSpent != null || cover != null) {
                FlowRow(
                    Modifier.padding(start = 32.dp + ROW_GAP, top = Spacing.space2),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (lastMonth != null) MtFilterChip(lastMonth, selected = false, onClick = onLastMonth, compact = true, leadingIcon = "history")
                    if (lastSpent != null) MtFilterChip(lastSpent, selected = false, onClick = onLastSpent, compact = true)
                    if (cover != null) MtFilterChip(cover, selected = false, onClick = onCover, compact = true)
                }
            }
        }
    }
}

/** The amount field of a row: no currency sign, right-aligned; the focused one shows an outline and a caret. */
@Composable
private fun AllocatePill(text: String, zero: Boolean, focused: Boolean, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier
            .widthIn(min = 104.dp)
            .height(40.dp)
            .clip(MtShapes.md)
            .background(if (focused) colors.surface else colors.surfaceContainerHigh)
            .then(if (focused) Modifier.border(2.dp, colors.primary, MtShapes.md) else Modifier)
            .clickable(onClickLabel = "Ввести сумму", role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.space3),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MonetaTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "pnum"),
            color = if (zero) colors.onSurfaceVariant else colors.onSurface,
            textAlign = TextAlign.End,
            softWrap = false,
            maxLines = 1,
        )
        if (focused) {
            Spacer(Modifier.width(2.dp))
            Box(Modifier.width(2.dp).height(20.dp).background(colors.primary))
        }
    }
}
