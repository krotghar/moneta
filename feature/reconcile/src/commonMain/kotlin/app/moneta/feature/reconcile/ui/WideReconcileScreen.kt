package app.moneta.feature.reconcile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtSegmentedButton
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.WideIconButton
import app.moneta.core.designsystem.component.menuAnchor
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.table.MtTable
import app.moneta.core.designsystem.table.MtTableGesture
import app.moneta.core.designsystem.table.MtTableHit
import app.moneta.core.designsystem.table.rememberMtTableState
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.AccountId
import app.moneta.feature.reconcile.logic.KeptSession
import app.moneta.feature.reconcile.logic.ReconcileEdits
import app.moneta.feature.reconcile.logic.ReconcileTexts
import app.moneta.feature.reconcile.logic.ReconcileUiState
import app.moneta.feature.reconcile.logic.ScrollSpot
import app.moneta.feature.reconcile.logic.SummaryUi
import app.moneta.feature.reconcile.logic.WideAction
import app.moneta.feature.reconcile.logic.WideResultUi
import app.moneta.feature.reconcile.logic.WideRow
import app.moneta.feature.reconcile.logic.mainAction
import app.moneta.feature.reconcile.logic.menuActions
import app.moneta.feature.reconcile.logic.secondAction
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** After an action the rows move: a second click of a double one would act on the row that came under the pointer. */
private val ACTION_PAUSE = 400.milliseconds

private val SEGMENTS_WIDTH = 260.dp

private class ClickPause(private val clock: TimeSource) {
    private var since: TimeMark? = null

    val active: Boolean get() = since?.let { it.elapsedNow() < ACTION_PAUSE } == true

    fun start() {
        since = clock.markNow()
    }
}

private class RowMenu(val row: WideRow, val anchor: Rect)

/**
 * «Сверка» on a wide window: one table, the statement on the left, the app on the right, the actions in the same row.
 * [current] is the newest result: an action is dropped when the row it was asked for is not the same any more.
 */
@Composable
internal fun WideReconcileScreen(
    result: WideResultUi,
    state: ReconcileUiState,
    kept: KeptSession,
    edits: ReconcileEdits,
    current: () -> WideResultUi?,
    onBack: () -> Unit,
    onSelectAccount: (AccountId) -> Unit,
    onPickFile: () -> Unit,
    onShowMatched: (Boolean) -> Unit,
    onAdd: (rowIndex: Int) -> Unit,
    clock: TimeSource,
) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    val size = LocalWindowLayout.current.size
    val widths = remember(size) { WideWidths.of(size) }
    val columns = remember(widths, colors.primary, extended) { wideColumns(widths, colors.primary, extended) }
    val secondColumn = widths.second != null
    val table = rememberMtTableState<String>()
    val pause = remember(clock) { ClickPause(clock) }
    var menu by remember { mutableStateOf<RowMenu?>(null) }

    // Rows that moved by themselves or got another pair, by a sync or a late write, put another action under the pointer.
    val order = result.visible.map { Triple(it.key, it.kind, it.operation?.id) }
    val first = remember { order }
    var moved by remember { mutableStateOf(false) }
    LaunchedEffect(order) {
        moved = moved || order != first
        if (moved) pause.start()
    }

    // The place in the table is good for this file and account only.
    val rowsOf = remember(table) { kept.state.value.let { it.file to it.accountId } }
    LaunchedEffect(table) {
        kept.scroll.takeIf { it.of == rowsOf }?.let { table.list.requestScrollToItem(it.index, it.offset) }
    }
    DisposableEffect(table) {
        onDispose {
            kept.scroll = ScrollSpot(table.list.firstVisibleItemIndex, table.list.firstVisibleItemScrollOffset, rowsOf)
        }
    }

    fun perform(shown: WideRow, action: WideAction) {
        val now = current()?.rows?.firstOrNull { it.key == shown.key } ?: return
        if (now.kind != shown.kind || now.statement != shown.statement || now.operation != shown.operation) return
        val accountId = state.selectedAccountId ?: return
        pause.start()
        val operation = shown.operation
        val rowIndex = shown.statement?.rowIndex
        when (action) {
            WideAction.Fix -> if (operation != null) shown.statement?.let { edits.fixAmount(operation, accountId, it.amountMinor) }
            WideAction.Add -> rowIndex?.let(onAdd)
            WideAction.Ignore -> rowIndex?.let { edits.ignoreRow(kept, it) }
            WideAction.Keep -> operation?.let { edits.keepOperation(kept, it.id) }
            WideAction.Delete -> operation?.let { edits.delete(it) }
            is WideAction.Move -> operation?.let { edits.move(it, accountId, action.target.id) }
        }
    }

    fun onHit(hit: MtTableHit<String>) {
        val row = result.visible.firstOrNull { it.key == hit.key } ?: return
        fun open(anchor: Rect) {
            if (row.menuActions(secondColumn).isNotEmpty()) menu = RowMenu(row, anchor)
        }
        when (hit.gesture) {
            MtTableGesture.Menu -> open(Rect(hit.at, hit.at))
            // Shift and Ctrl/Cmd pick rows out: nothing is done by such a click.
            MtTableGesture.Click -> if (hit.column in WideColumn.actions && !hit.shift && !hit.command && !pause.active) {
                when (hit.column) {
                    WideColumn.MAIN -> row.mainAction?.let { perform(row, it) }
                    WideColumn.SECOND -> row.secondAction?.let { perform(row, it) }
                    else -> open(hit.cell)
                }
            }
            MtTableGesture.DoubleClick -> Unit
        }
    }

    MtShortcuts { it.command && !it.shift && it.key == Key.Z && edits.undoAfterWrites() }

    Column(Modifier.fillMaxSize()) {
        Header(result, state, onBack, onSelectAccount, onPickFile, onShowMatched)
        Summary(result.summary, result.pending.size) {
            pause.start()
            edits.markMatched(result.pending)
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Spacing.space2)) {
            if (result.visible.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(Spacing.space8),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.space3, Alignment.CenterVertically),
                ) {
                    MtIcon("task_alt", size = 40.dp, tint = colors.onSurfaceVariant)
                    Text(
                        if (result.summary.balanced) ReconcileTexts.ALL_MATCHED else ReconcileTexts.ALL_SORTED,
                        style = MonetaTheme.typography.titleMedium,
                        color = colors.onSurface,
                    )
                }
            } else {
                MtTable(
                    rows = result.visible,
                    key = { it.key },
                    columns = columns,
                    state = table,
                    rowDescription = ::describe,
                    onHit = { onHit(it) },
                    rowHeight = 40.dp,
                )
            }
        }
    }

    menu?.let { open ->
        val close = { if (menu === open) menu = null }
        MtAnchoredMenu(
            open.anchor,
            open.row.menuActions(secondColumn).map { action ->
                MtMenuEntry.Item(actionText(open.row, action), danger = action == WideAction.Delete) { perform(open.row, action) }
            },
            close,
            width = 280.dp,
        )
    }
}

private fun describe(row: WideRow): String = listOf(
    row.dateText,
    row.statement?.let { "${it.name} ${it.amount}" } ?: "нет в выписке",
    row.app?.let { "${it.title} ${it.signedAmount}" } ?: "нет в приложении",
).joinToString(", ")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(
    result: WideResultUi,
    state: ReconcileUiState,
    onBack: () -> Unit,
    onSelectAccount: (AccountId) -> Unit,
    onPickFile: () -> Unit,
    onShowMatched: (Boolean) -> Unit,
) {
    val colors = MonetaTheme.colors
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var choosing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.space4, vertical = Spacing.space2)) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
            verticalArrangement = Arrangement.spacedBy(Spacing.space2),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            WideIconButton("arrow_back", ReconcileTexts.BACK, onBack)
            Text(ReconcileTexts.RESULT_TITLE, style = MonetaTheme.typography.titleLarge, color = colors.onSurface)
            MtFilterChip(
                label = state.accounts.firstOrNull { it.id == state.selectedAccountId }?.name.orEmpty(),
                selected = true,
                onClick = { choosing = true },
                modifier = Modifier.menuAnchor { anchor = it },
                dropdown = true,
            )
            WideButton(ReconcileTexts.OTHER_STATEMENT, onPickFile, style = WideButtonStyle.Outlined, icon = "upload_file")
            Text(result.title, style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                MtSegmentedButton(
                    options = listOf(ReconcileTexts.todo(result.todo), ReconcileTexts.all(result.all)),
                    selectedIndex = if (result.showMatched) 1 else 0,
                    onSelect = { onShowMatched(it == 1) },
                    modifier = Modifier.width(SEGMENTS_WIDTH),
                    showCheck = false,
                    widthByContent = true,
                )
            }
        }
        Text(
            ReconcileTexts.MEMORY_NOTE,
            Modifier.padding(top = Spacing.space1),
            style = MonetaTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (choosing) {
        MtAnchoredMenu(
            anchor,
            state.accounts.map { account ->
                MtMenuEntry.Item(account.name, icon = account.icon, selected = account.id == state.selectedAccountId) {
                    onSelectAccount(account.id)
                }
            },
            { choosing = false },
            width = 280.dp,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Summary(summary: SummaryUi, pending: Int, onMarkMatched: () -> Unit) {
    val colors = MonetaTheme.colors
    val accent = if (summary.balanced) MonetaTheme.extendedColors.amountIncome else MonetaTheme.extendedColors.budgetWarn
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.space4)
            .padding(bottom = Spacing.space2)
            .clip(MtShapes.lg)
            .background(colors.surfaceContainerLow)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The button is measured first: the figures wrap, its count is never cut off.
        FlowRow(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space6),
            verticalArrangement = Arrangement.spacedBy(Spacing.space2),
        ) {
            Figure(summary.statementLabel, summary.statementAmount)
            Figure(summary.appLabel, summary.appAmount)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
                MtIcon(if (summary.balanced) "check_circle" else "warning", size = 18.dp, tint = accent)
                Figure(summary.differenceLabel, summary.differenceAmount)
            }
        }
        if (pending > 0) WideButton(ReconcileTexts.markMatched(pending), onMarkMatched, icon = "done_all")
    }
}

@Composable
private fun Figure(label: String, value: String) {
    Column {
        Text(label, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.onSurfaceVariant, maxLines = 1)
        Text(
            withCurrencyGlyphs(value),
            style = MonetaTheme.amountTypography.medium,
            color = MonetaTheme.colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}
