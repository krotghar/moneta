package app.moneta.feature.operations.table

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.LocalTouchInput
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtSkeleton
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.WideIconButton
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.component.menuAnchor
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.table.MtEntryLine
import app.moneta.core.designsystem.table.MtSort
import app.moneta.core.designsystem.table.MtTable
import app.moneta.core.designsystem.text.SectionName
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.operation.OperationKind
import app.moneta.feature.operations.table.line.LineHost
import app.moneta.feature.operations.table.logic.TableFilter
import app.moneta.feature.operations.table.logic.TableSort
import app.moneta.feature.operations.table.logic.TableSortKey
import app.moneta.feature.operations.table.logic.TableTotals
import app.moneta.feature.operations.table.logic.TableView
import kotlinx.datetime.YearMonth

private const val SEARCH_HINT = "Получатель, комментарий, сумма"
private val SidePadding = 18.dp
private val SearchShape = RoundedCornerShape(9.dp)

/** «12 операций». */
internal fun operationCount(count: Int): String = "$count ${ruPlural(count, "операция", "операции", "операций")}"

/** «Декабрь 2026»: the year is always there. */
internal fun monthTitle(month: YearMonth): String = RuDates.monthName(month, currentYear = 0)

/** The section «Операции» on a wide window: the month and the search, the filters, the table. */
@Composable
internal fun OperationsTable(host: TableHost, lines: LineHost, state: TableUiState, onRecurring: () -> Unit, modifier: Modifier = Modifier) {
    val content = state as? TableUiState.Content
    Column(modifier.fillMaxSize()) {
        TableTitle(host, content, onRecurring)
        if (content == null) {
            MtSkeleton(SkeletonKind.Table)
            return@Column
        }
        FollowFilter(host, content.filter)
        KeepMarks(host, content)
        TableFilters(host, content)
        val window = LocalWindowLayout.current
        val widths = remember(window) { TableWidths.of(window) }
        val touch = LocalTouchInput.current
        val line = lines.shownLine(withComment = widths.comment != null, today = content.base.refs.today).takeIf { !touch }
        LaunchedEffect(lines.asked) { if (lines.asked) lines.ask() }
        Box(Modifier.weight(1f)) {
            if (content.rows.isNotEmpty() || line != null) Rows(host, content, widths, line, lines)
            if (content.rows.isEmpty()) EmptyTable(host.model, content)
        }
        BulkStrip(host, content)
    }
}

@Composable
private fun KeepMarks(host: TableHost, content: TableUiState.Content) {
    LaunchedEffect(host) {
        snapshotFlow { host.table.marked }.collect {
            host.model.setMarks(it)
            // The card of the selection has covered the one that was open.
            if (it.isNotEmpty()) host.forgetReachable()
        }
    }
    // Without rows the table is gone and would keep the marks for those that come back.
    val nothing = content.hasNothing
    LaunchedEffect(nothing) { if (nothing) host.table.clearMarks() }
    LaunchedEffect(content.base) { host.settle(content.base) }
    // A frame later: a menu gives the focus back to its chip as it closes, and a table left empty comes with its rows.
    val hasRows = content.rows.isNotEmpty()
    LaunchedEffect(host.focusAsked, hasRows) {
        if (!host.focusAsked || !hasRows) return@LaunchedEffect
        withFrameNanos {}
        // The line may have been opened meanwhile, and the keys are its.
        if (host.focusAsked) host.table.focus()
        host.focusAsked = false
    }
}

/** Not for the filter the table is opened with: its place is restored with the screen. */
@Composable
private fun FollowFilter(host: TableHost, filter: TableFilter) {
    var followed by remember(host) { mutableStateOf(filter) }
    // Before the new rows are laid out: the list would first keep the row it stood at.
    SideEffect {
        if (filter != followed) {
            followed = filter
            host.onFilterChanged(filter)
        }
    }
}

@Composable
private fun Rows(host: TableHost, content: TableUiState.Content, widths: TableWidths, line: MtEntryLine?, lines: LineHost) {
    SideEffect { host.commentColumn = widths.comment != null }
    val extended = MonetaTheme.extendedColors
    val shown by rememberUpdatedState(content)
    val showAuthor = content.base.refs.authors.isNotEmpty()
    val check = MonetaTheme.colors.primary
    val columns = remember(widths, extended, showAuthor, host, check) {
        tableColumns(TableLook(widths, extended, showAuthor) { shown }, host.edits, check)
    }
    val today = content.base.refs.today
    MtTable(
        rows = content.rows,
        key = { it.key },
        columns = columns,
        state = host.table,
        rowDescription = { it.description(today) },
        modifier = Modifier.onGloballyPositioned { host.tableArea = it.boundsInWindow() },
        onCurrent = { host.onCurrent(it) },
        onHit = {
            lines.opened()
            host.onHit(it)
        },
        onKey = { lines.onTableKey(it) || host.onTableKey(it) },
        onPreviewKey = {
            host.onAnyKey(it)
            lines.onAnyKey(it)
        },
        sort = content.sort.asHeader(),
        onSort = { host.model.setSort(TableSort(if (it.column == TableColumn.AMOUNT) TableSortKey.Amount else TableSortKey.Date, it.descending)) },
        line = line,
    )
}

private fun TableSort.asHeader() = MtSort(if (key == TableSortKey.Amount) TableColumn.AMOUNT else TableColumn.DATE, descending)

@Composable
private fun TableTitle(host: TableHost, content: TableUiState.Content?, onRecurring: () -> Unit) {
    val colors = MonetaTheme.colors
    val size = LocalWindowLayout.current.size ?: WideSize.Compact
    val tight = size <= WideSize.Medium
    Row(
        Modifier.fillMaxWidth().padding(start = SidePadding, end = SidePadding, top = 13.dp, bottom = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Операции",
            style = MonetaTheme.typography.titleLarge.copy(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
            color = colors.onSurface,
            maxLines = 1,
        )
        if (content != null) MonthStepper(host, content)
        Totals(content?.totals, showCount = !tight, Modifier.weight(1f))
        WideIconButton("event_repeat", SectionName.Recurring.title, onRecurring)
        SearchBox(
            host,
            Modifier.width(
                when {
                    tight -> 210.dp
                    size == WideSize.Large -> 270.dp
                    else -> 360.dp
                },
            ),
        )
    }
}

@Composable
private fun MonthStepper(host: TableHost, content: TableUiState.Content) {
    val filter = content.filter
    val months = content.base.months
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var open by remember { mutableStateOf(false) }
    val month = filter.month
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepButton("chevron_left", "Предыдущий месяц", filter.canStep && (month == null || month > months.start)) { host.step(-1) }
        Box(
            Modifier
                .menuAnchor { anchor = it }
                .widthIn(min = 118.dp)
                .height(denseHeight(32.dp))
                .clip(MtShapes.sm)
                .clickable(role = Role.DropdownList) {
                    host.leaveField()
                    open = true
                }
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (filter.allTime || month == null) ALL_TIME else monthTitle(month),
                style = MonetaTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MonetaTheme.colors.onSurface,
                maxLines = 1,
            )
        }
        StepButton("chevron_right", "Следующий месяц", filter.canStep && (month == null || month < months.endInclusive)) { host.step(1) }
    }
    if (open) MtAnchoredMenu(anchor, monthEntries(content, host.model::setMonth), { open = false }, width = 290.dp)
}

@Composable
private fun StepButton(icon: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    val tint = MonetaTheme.colors.onSurfaceVariant
    Box(
        Modifier
            .size(denseHeight(32.dp))
            .clip(MtShapes.sm)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MtIcon(icon, contentDescription = description, size = 20.dp, tint = if (enabled) tint else tint.copy(alpha = 0.3f))
    }
}

/** «12 операций · −118 600 ֏ · +650 000 ֏», the income in its colour; without room for all the count goes first, then the income. */
@Composable
private fun Totals(totals: TableTotals?, showCount: Boolean, modifier: Modifier) {
    val colors = MonetaTheme.colors
    val income = MonetaTheme.extendedColors.amountIncome
    val style = MonetaTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontFeatureSettings = "tnum")
    val measurer = rememberTextMeasurer()

    val amounts = totals?.amounts?.split(SEPARATOR).orEmpty().map { withCurrencyGlyphs(it) }

    fun text(withCount: Boolean, shown: Int = amounts.size) = buildAnnotatedString {
        if (totals == null) return@buildAnnotatedString
        if (withCount) append(operationCount(totals.count))
        amounts.take(shown).forEachIndexed { index, amount ->
            if (index > 0 || withCount) append(SEPARATOR)
            withStyle(SpanStyle(color = if ('+' in amount) income else colors.onSurface, fontWeight = FontWeight.SemiBold)) {
                append(amount)
            }
        }
    }
    BoxWithConstraints(modifier) {
        fun fits(text: AnnotatedString) = measurer.measure(text, style, maxLines = 1).size.width <= constraints.maxWidth
        val full = text(withCount = true)
        val both = text(withCount = false)
        Text(
            when {
                showCount && fits(full) -> full
                fits(both) -> both
                else -> text(withCount = false, shown = 1)
            },
            style = style,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchBox(host: TableHost, modifier: Modifier) {
    val colors = MonetaTheme.colors
    val model = host.model
    var focused by remember { mutableStateOf(false) }
    val style = MonetaTheme.typography.bodyMedium
    Row(
        modifier
            .height(denseHeight(34.dp))
            .clip(SearchShape)
            .background(colors.surfaceContainerHigh)
            .border(2.dp, if (focused) colors.primary else Color.Transparent, SearchShape)
            .padding(start = 10.dp, end = if (model.query.isEmpty()) 10.dp else 1.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon("search", size = 18.dp, tint = colors.onSurfaceVariant)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (model.query.isEmpty()) {
                Text(SEARCH_HINT, style = style, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = model.query,
                onValueChange = host::search,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(host.searchFocus)
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent { event ->
                        val down = event.type == KeyEventType.KeyDown
                        when (event.key) {
                            Key.Escape -> {
                                if (down) host.search("")
                                host.leaveSearch(byEscape = down)
                                true
                            }
                            Key.Enter, Key.NumPadEnter -> {
                                if (down) host.leaveSearch(byEscape = false)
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
                keyboardActions = KeyboardActions(onSearch = { host.leaveSearch(byEscape = false) }),
            )
        }
        when {
            model.query.isNotEmpty() -> WideIconButton("close", "Очистить", {
                host.search("")
                host.searchFocus.requestFocus()
            })
            !LocalTouchInput.current -> KeyName("/")
        }
    }
}

@Composable
private fun KeyName(text: String) {
    val color = MonetaTheme.colors.onSurfaceVariant
    Text(
        text,
        Modifier.clip(MtShapes.xs).background(color.copy(alpha = 0.13f)).padding(horizontal = 5.dp),
        style = MonetaTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
        color = color,
    )
}

@Composable
private fun TableFilters(host: TableHost, content: TableUiState.Content) {
    val model = host.model
    val filter = content.filter
    val refs = content.base.refs
    val counters = content.base.counters
    val tight = (LocalWindowLayout.current.size ?: WideSize.Compact) <= WideSize.Medium
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = SidePadding, end = SidePadding, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TableChip(
            "Разнести ${content.toSortOut}",
            filter.view == TableView.Uncategorized,
            { host.setView(TableView.Uncategorized) },
            icon = "help",
            tint = MonetaTheme.extendedColors.budgetWarn.takeIf { content.toSortOut > 0 },
        )
        TableChip(
            "${if (tight) "Ждут" else "Ждут «Провести»"} ${counters.awaiting}",
            filter.view == TableView.Awaiting,
            { host.setView(TableView.Awaiting) },
            icon = "event_repeat",
            tint = MonetaTheme.extendedColors.planned,
        )
        val account = filter.accountId?.let(refs.names.accounts::get)
        MenuChip(host, account?.name ?: "Счёт", account != null, width = 330.dp) { accountEntries(content, model::setAccount) }
        val category = filter.categoryId?.let(refs.names.categories::get)
        val extended = MonetaTheme.extendedColors
        MenuChip(host, category?.name ?: "Категория", category != null, "Категория: начните печатать", 340.dp) {
            categoryFilterEntries(content, { extended.category(it) }, model::setCategory)
        }
        MenuChip(host, filter.kind?.let(::kindTitle) ?: "Тип", filter.kind != null) { kindEntries(filter.kind, model::setKind) }
        val tag = filter.tagId?.let(refs.names.tags::get)
        MenuChip(host, tag?.name ?: "Метка", tag != null) { tagEntries(content, model::setTag) }
        if (content.hasChips) TableChip("Сбросить", selected = false, onClick = host::reset, icon = "close", outlined = false)
    }
}

@Composable
private fun MenuChip(
    host: TableHost,
    label: String,
    selected: Boolean,
    searchHint: String? = null,
    width: Dp = 240.dp,
    entries: () -> List<MtMenuEntry>,
) {
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var open by remember { mutableStateOf(false) }
    val show = {
        host.leaveField()
        open = true
    }
    TableChip(label, selected, show, Modifier.menuAnchor { anchor = it }, dropdown = true)
    val close = {
        open = false
        host.focusAsked = true
    }
    if (open) MtAnchoredMenu(anchor, remember { entries() }, close, searchHint, width)
}

@Composable
private fun TableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: String? = null,
    /** Of the label and the icon while the chip is not selected. */
    tint: Color? = null,
    dropdown: Boolean = false,
    outlined: Boolean = true,
) {
    val colors = MonetaTheme.colors
    val color = if (selected) colors.onSecondaryContainer else tint ?: colors.onSurface
    val border = if (selected || !outlined) Color.Transparent else colors.outlineVariant
    Row(
        modifier
            .height(denseHeight(30.dp))
            .clip(MtShapes.sm)
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .border(1.dp, border, MtShapes.sm)
            .clickable(role = if (dropdown) Role.DropdownList else Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) MtIcon(icon, size = 16.dp, tint = color)
        Text(
            label,
            Modifier.widthIn(max = 220.dp),
            style = MonetaTheme.typography.bodyMedium.copy(fontSize = 13.sp),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (dropdown) MtIcon("arrow_drop_down", size = 16.dp, tint = color)
    }
}

private class EmptyText(val icon: String, val title: String, val text: String)

private fun emptyText(content: TableUiState.Content): EmptyText {
    val filter = content.filter
    val month = filter.month
    return when {
        filter.view == TableView.Uncategorized && content.base.counters.uncategorized == 0 ->
            EmptyText("task_alt", "Всё разнесено", "Операций без категории больше нет.")
        filter.view == TableView.Awaiting && content.base.counters.awaiting == 0 ->
            EmptyText("task_alt", "Всё проведено", "Операций, которые ждут «Провести», нет.")
        content.hasChips || filter.query.isNotBlank() ->
            EmptyText("search_off", "Ничего не нашлось", "Уберите часть условий или поищите по сумме.")
        content.base.operations.rows.isEmpty() || month == null ->
            EmptyText("receipt_long", "Операций пока нет", "Добавьте первую кнопкой «Новая операция».")
        month < content.base.refs.today.let { YearMonth(it.year, it.month) } ->
            EmptyText("event_busy", "В этом месяце операций нет", "Выберите другой месяц.")
        else -> EmptyText("event_busy", "В этом месяце операций ещё нет", "Выберите другой месяц или добавьте операцию.")
    }
}

@Composable
private fun EmptyTable(model: OperationsTableViewModel, content: TableUiState.Content) {
    val colors = MonetaTheme.colors
    val text = emptyText(content)
    Column(
        Modifier.fillMaxSize().padding(SidePadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        MtIcon(text.icon, size = 34.dp, tint = colors.onSurfaceVariant)
        val style = MonetaTheme.typography.bodyMedium
        Text(text.title, style = style, color = colors.onSurface)
        Text(text.text, Modifier.widthIn(max = 300.dp), style = style, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        val narrowed = content.hasChips || content.filter.query.isNotBlank()
        if (narrowed || (content.base.operations.rows.isNotEmpty() && content.filter.month != null)) {
            Spacer(Modifier.height(4.dp))
            WideButton("Показать все", { if (narrowed) model.reset() else model.setMonth(null) }, style = WideButtonStyle.Outlined)
        }
    }
}

internal const val ALL_TIME = "Всё время"
private const val SEPARATOR = " · "

internal fun kindTitle(kind: OperationKind): String = when (kind) {
    OperationKind.EXPENSE -> "Расходы"
    OperationKind.INCOME -> "Доходы"
    OperationKind.TRANSFER -> "Переводы"
    OperationKind.DEBT -> "Долги"
}
