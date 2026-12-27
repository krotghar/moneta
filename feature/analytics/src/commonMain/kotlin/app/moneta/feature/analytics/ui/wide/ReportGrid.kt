package app.moneta.feature.analytics.ui.wide

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.designsystem.theme.MonetaTheme
import kotlinx.coroutines.launch

/** A column of [ReportGrid]: [width] wide, or by [weight] of what is left. [opens] — its cells are chosen one by one. */
internal class GridColumn<T>(
    val title: String,
    val width: Dp = 0.dp,
    val weight: Float = 0f,
    val end: Boolean = false,
    val opens: Boolean = false,
    val strong: Boolean = false,
    val cell: @Composable BoxScope.(T) -> Unit,
)

internal enum class GridRowKind { Row, Group, Title }

/** A chosen place: [column] is `null` where rows are chosen whole. */
internal data class GridSpot(val row: String, val column: Int?)

/** One step of the arrows over [rows] (keys of the rows that can be chosen) and [columns] (empty — whole rows), at first to [home]. */
internal fun gridStep(from: GridSpot?, rows: List<String>, columns: List<Int>, down: Int, right: Int, home: Int? = columns.lastOrNull()): GridSpot? {
    if (rows.isEmpty()) return null
    val row = rows.indexOf(from?.row)
    if (row < 0) return GridSpot(if (down < 0) rows.last() else rows.first(), home)
    val column = columns.indexOf(from?.column)
    return GridSpot(
        rows[(row + down).coerceIn(rows.indices)],
        if (columns.isEmpty()) null else columns[(if (column < 0) columns.lastIndex else column + right).coerceIn(columns.indices)],
    )
}

@Stable
internal class ReportGridState(val list: LazyListState) {
    var cursor by mutableStateOf<GridSpot?>(null)
    val focus = FocusRequester()
}

@Composable
internal fun rememberReportGridState(): ReportGridState {
    val list = rememberLazyListState()
    return remember(list) { ReportGridState(list) }
}

internal val ArrowKeys = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)
private val GridSide = 18.dp
private val GridGap = 10.dp

/**
 * A table of a report, only for reading: what is under the click opens in the card. The arrows move over the rows (and
 * the cells of `opens` columns); next to the table the card follows them, over it, or without [opensByArrows], it opens
 * by Enter. [homeColumn] is chosen where a row is. Unlike `MtTable`
 * the cells are composed: they hold bars, small charts and colours.
 */
@Composable
internal fun <T> ReportGrid(
    rows: List<T>,
    key: (T) -> String,
    columns: List<GridColumn<T>>,
    description: (T) -> String,
    onOpen: (T, Int?) -> Unit,
    modifier: Modifier = Modifier,
    state: ReportGridState = rememberReportGridState(),
    kind: (T) -> GridRowKind = { GridRowKind.Row },
    canOpen: (T) -> Boolean = { kind(it) != GridRowKind.Title },
    isOpen: (T, Int?) -> Boolean = { _, _ -> false },
    rowHeight: Dp = 36.dp,
    opensByArrows: Boolean = true,
    homeColumn: Int? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val overlays = LocalWindowLayout.current.size?.cardOverlays == true
    val opening = columns.indices.filter { columns[it].opens }
    var focused by remember { mutableStateOf(false) }
    val height = denseHeight(rowHeight)
    val home = homeColumn ?: opening.lastOrNull()

    fun open(spot: GridSpot) = rows.firstOrNull { key(it) == spot.row }?.let { onOpen(it, spot.column) }

    fun move(down: Int, right: Int) {
        val spot = gridStep(state.cursor, rows.filter(canOpen).map(key), opening, down, right, home) ?: return
        state.cursor = spot
        if (opensByArrows && !overlays) open(spot)
        val index = rows.indexOfFirst { key(it) == spot.row }
        val visible = state.list.layoutInfo.visibleItemsInfo
        val shown = visible.firstOrNull { it.index == index }
        val fits = shown != null && shown.offset >= 0 && shown.offset + shown.size <= state.list.layoutInfo.viewportEndOffset
        if (!fits) scope.launch { state.list.scrollToItem(if (down > 0) (index - visible.size + 2).coerceAtLeast(0) else index) }
    }

    /** `true` — the key is the table's, whether pressed in it or, with nothing focused, anywhere in the section. */
    fun take(key: Key, act: Boolean): Boolean {
        when (key) {
            Key.DirectionDown -> if (act) move(1, 0)
            Key.DirectionUp -> if (act) move(-1, 0)
            Key.DirectionLeft -> if (opening.isEmpty()) return false else if (act) move(0, -1)
            Key.DirectionRight -> if (opening.isEmpty()) return false else if (act) move(0, 1)
            Key.Enter, Key.NumPadEnter, Key.Spacebar -> if (act) state.cursor?.let(::open)
            else -> return false
        }
        return true
    }
    MtShortcuts { shortcut ->
        val arrow = shortcut.key in ArrowKeys && !shortcut.command
        if (arrow) state.focus.requestFocus()
        arrow && take(shortcut.key, act = true)
    }

    Column(modifier) {
        GridHeader(columns)
        LazyColumn(
            Modifier
                .fillMaxSize()
                .focusRequester(state.focus)
                .onFocusChanged { focused = it.hasFocus }
                .onKeyEvent { take(it.key, act = it.type == KeyEventType.KeyDown) }
                .focusable(),
            state = state.list,
            contentPadding = PaddingValues(bottom = 18.dp),
        ) {
            items(rows.size, key = { key(rows[it]) }) { index ->
                val row = rows[index]
                GridRow(
                    row = row,
                    columns = columns,
                    kind = kind(row),
                    height = height,
                    description = description(row),
                    cursor = state.cursor.takeIf { focused && it?.row == key(row) },
                    isOpen = { column -> isOpen(row, column) },
                    onClick = if (canOpen(row)) {
                        { column ->
                            state.cursor = GridSpot(key(row), column ?: home)
                            state.focus.requestFocus()
                            onOpen(row, column)
                        }
                    } else {
                        null
                    },
                )
            }
            if (footer != null) item(key = "grid-footer") { Box(Modifier.padding(horizontal = GridSide, vertical = 10.dp)) { footer() } }
        }
    }
}

@Composable
private fun <T> RowScope.columnWidth(column: GridColumn<T>): Modifier =
    if (column.weight > 0f) Modifier.weight(column.weight) else Modifier.width(column.width)

@Composable
private fun <T> GridHeader(columns: List<GridColumn<T>>, side: Dp = GridSide) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().height(30.dp).padding(horizontal = side),
        horizontalArrangement = Arrangement.spacedBy(GridGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        columns.forEach { column ->
            Text(
                withCurrencyGlyphs(column.title),
                columnWidth(column),
                style = MonetaTheme.typography.bodySmall.copy(fontWeight = if (column.strong) FontWeight.SemiBold else FontWeight.Normal),
                color = if (column.strong) colors.onSurface else colors.onSurfaceVariant,
                textAlign = if (column.end) TextAlign.End else TextAlign.Start,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    HorizontalDivider(color = colors.surfaceContainerHighest)
}

@Composable
private fun <T> GridRow(
    row: T,
    columns: List<GridColumn<T>>,
    kind: GridRowKind,
    height: Dp,
    description: String?,
    cursor: GridSpot?,
    isOpen: (Int?) -> Boolean,
    onClick: ((Int?) -> Unit)?,
    side: Dp = GridSide,
) {
    val colors = MonetaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val open = isOpen(null)
    val background = when {
        open -> colors.secondaryContainer
        hovered && onClick != null -> colors.surfaceContainerHigh
        kind == GridRowKind.Group -> colors.surfaceContainerLow
        else -> Color.Transparent
    }
    Column(
        Modifier
            .fillMaxWidth()
            .semantics {
                if (description != null) contentDescription = description
                selected = open
            }
            .then(
                // The arrows of the table move the choice, so the rows themselves are not stops of Tab.
                if (onClick == null) Modifier else Modifier
                    .focusProperties { canFocus = false }
                    .clickable(interaction, indication = null, role = Role.Button) { onClick(null) },
            ),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(height)
                .background(background)
                .then(if (cursor != null && cursor.column == null && !open) Modifier.border(1.dp, colors.primary) else Modifier)
                .padding(horizontal = side),
            horizontalArrangement = Arrangement.spacedBy(GridGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            columns.forEachIndexed { index, column ->
                val chosen = column.opens && isOpen(index)
                val marked = column.opens && cursor?.column == index
                Box(
                    columnWidth(column)
                        .fillMaxHeight()
                        .then(
                            if (column.opens && onClick != null) {
                                Modifier.focusProperties { canFocus = false }.clickable(role = Role.Button) { onClick(index) }
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = if (column.end) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    column.cell(this, row)
                    if (chosen || marked) Box(Modifier.fillMaxSize().border(if (chosen) 2.dp else 1.dp, colors.primary))
                }
            }
        }
        HorizontalDivider(color = colors.surfaceContainerHighest)
    }
}

/** The same table inside a card, as long as its rows. */
@Composable
internal fun <T> PlainTable(
    rows: List<T>,
    columns: List<GridColumn<T>>,
    isOpen: (T) -> Boolean = { false },
    onClick: ((T) -> Unit)? = null,
) {
    Column {
        GridHeader(columns, side = 0.dp)
        rows.forEach { row ->
            GridRow(
                row = row,
                columns = columns,
                kind = GridRowKind.Row,
                height = denseHeight(32.dp),
                description = null,
                cursor = null,
                isOpen = { it == null && isOpen(row) },
                onClick = onClick?.let { click -> { _ -> click(row) } },
                side = 0.dp,
            )
        }
    }
}

/** Text of a cell: 13,5, digits of one width, cut at the edge. */
@Composable
internal fun GridText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MonetaTheme.colors.onSurface,
    bold: Boolean = false,
) {
    Text(
        withCurrencyGlyphs(text),
        modifier,
        style = MonetaTheme.typography.bodyMedium.copy(
            fontSize = 13.5.sp,
            lineHeight = 19.5.sp,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            fontFeatureSettings = "tnum",
        ),
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
