package app.moneta.feature.budget.wide

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.table.MtCellField
import app.moneta.core.designsystem.table.MtCellScope
import app.moneta.core.designsystem.table.MtTableColumn
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.AllocationInput
import app.moneta.feature.budget.state.BudgetRow
import app.moneta.feature.budget.state.BudgetRowKey
import app.moneta.feature.budget.state.RowMark
import app.moneta.feature.budget.state.allocationPreview
import app.moneta.feature.budget.ui.RuDates
import androidx.compose.runtime.DisposableEffect
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth

internal const val NAME_COLUMN = "name"
internal const val ALLOCATED_COLUMN = "allocated"

/** What the columns depend on besides the width. */
internal data class ColumnsState(
    val month: YearMonth,
    /** The past months, the oldest first. */
    val past: List<YearMonth>,
    /** Those of them «Обычно» is averaged over. */
    val counted: List<YearMonth>,
    val beforeStart: Boolean,
    val digits: Int,
)

private fun monthShort(month: YearMonth): String = RuDates.nominative(month).take(3)

/** An amount for the hint: the cell may cut it. */
private fun inFull(value: Money?): String? = value?.takeUnless { it.isZero }?.let(AllocateEditor::plain)

@Composable
internal fun budgetColumns(
    size: WideSize,
    past: Boolean,
    state: ColumnsState,
    onWrite: (BudgetRow, YearMonth, AllocationInput) -> Unit,
    /** A field gone with a text that is no amount. */
    onRejected: (BudgetRow, String) -> Unit,
): List<MtTableColumn<BudgetRow>> {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    val write by rememberUpdatedState(onWrite)
    val rejected by rememberUpdatedState(onRejected)
    return remember(size, past, state, colors, extended) {
        // Past months on the narrowest wide window take the set of the medium one: theirs does not fit.
        val set = if (past && size == WideSize.Compact) WideSize.Medium else size
        val medium = set == WideSize.Medium
        val extraLarge = set == WideSize.ExtraLarge

        fun width(medium_: Int, usual: Int, large: Int) = when {
            medium -> medium_
            extraLarge -> large
            else -> usual
        }.dp

        fun MtCellScope.amount(value: Money?, zero: String = "\u2014", color: androidx.compose.ui.graphics.Color = content) {
            when {
                value == null -> text("\u2014", muted)
                value.isZero -> text(zero, muted)
                else -> text(AllocateEditor.plain(value), color)
            }
        }

        val name = MtTableColumn<BudgetRow>(
            NAME_COLUMN,
            "Конверт",
            when {
                past && !state.beforeStart -> width(140, 170, 200)
                else -> width(170, 190, 260)
            },
            weight = when {
                past && !state.beforeStart -> if (extraLarge) 1.5f else 1.3f
                medium -> 1.4f
                else -> 1.5f
            },
        ) { row ->
            val folded = row.collapsed
            if (folded != null) icon(if (folded) "chevron_right" else "expand_more")
            if (row.child) part(20.dp)
            val visual = row.visual
            if (visual != null && folded == null) avatar(visual.icon, extended.category(visual.color))
            val own = row.child && visual == null
            val color = if (own) muted else content
            if (row.archived) {
                text(row.name, color, keep = tagWidth("архив"))
                tag("архив")
            } else {
                text(row.name, color)
            }
        }

        val allocated = MtTableColumn<BudgetRow>(
            ALLOCATED_COLUMN,
            "Распределено",
            if (past && !state.beforeStart) 84.dp else width(100, 104, 118),
            end = true,
            framed = { it.editable },
            editor = { row ->
                AllocatedField(row, state.digits, { r, month, input -> write(r, month, input) }, { r, text -> rejected(r, text) })
            },
            editable = { it.editable },
            hint = { inFull(it.allocated) },
        ) { row -> amount(row.allocated, zero = "0") }

        val spent = MtTableColumn<BudgetRow>(
            "spent",
            "Потрачено",
            width(88, 92, 100),
            end = true,
            hint = { row ->
                if (row.refunds.isZero) {
                    inFull(row.spent)
                } else {
                    "Расход ${AllocateEditor.plain(row.expense)} \u00B7 возвраты ${AllocateEditor.plain(row.refunds)}"
                }
            },
        ) { row -> amount(row.spent) }

        val available = MtTableColumn<BudgetRow>(
            "available",
            "Доступно",
            if (past) 104.dp else width(104, 108, 108),
            end = true,
            hint = { it.note ?: inFull(it.available) },
        ) { row ->
            val value = row.available ?: return@MtTableColumn
            if (row.key is BudgetRowKey.Envelope || row.key == BudgetRowKey.Uncategorized) {
                val text = AllocateEditor.plain(value)
                when {
                    value.amountMinor > 0 -> pill(text, extended.budgetOkContainer, extended.onBudgetOkContainer)
                    value.amountMinor < 0 -> pill(text, colors.errorContainer, colors.onErrorContainer)
                    else -> pill(text, colors.surfaceContainerHigh, colors.onSurfaceVariant)
                }
            } else {
                text(AllocateEditor.plain(value), if (value.amountMinor < 0) error else content)
            }
            when (row.mark) {
                RowMark.Covered -> icon("shield", size = 16.dp)
                RowMark.Planned -> icon("event_upcoming", extended.planned, size = 16.dp)
                RowMark.Short -> icon("warning", extended.budgetWarn, size = 16.dp)
                null -> Unit
            }
        }

        val usual = MtTableColumn<BudgetRow>(
            "usual",
            "Обычно",
            width(78, 78, 100),
            end = true,
            hint = { row -> row.usual?.let { "среднее за ${state.counted.joinToString(", ", transform = ::monthShort)}" } },
        ) { row -> amount(row.usual, color = muted) }

        val spark = MtTableColumn<BudgetRow>(
            "spark",
            (state.past + state.month).joinToString(" \u00B7 ", transform = ::monthShort),
            110.dp,
            weight = 0.6f,
            hint = { row ->
                (state.past.zip(row.past.map { it?.spent }) + (state.month to row.spent))
                    .joinToString(" \u00B7 ") { (month, value) -> "${monthShort(month)}: ${value?.let(AllocateEditor::plain) ?: "\u2014"}" }
            },
        ) { row ->
            val values = row.past.map { it?.spent?.amountMinor ?: 0L } + row.spent.amountMinor
            val most = values.max().coerceAtLeast(1L)
            part(110.dp) { bounds ->
                val gap = 3.dp.toPx()
                val bar = minOf((bounds.width - gap * (values.size - 1)) / values.size, 20.dp.toPx())
                val full = 22.dp.toPx()
                val bottom = bounds.center.y + full / 2
                values.forEachIndexed { i, value ->
                    val height = (full * value / most).coerceAtLeast(2.dp.toPx())
                    drawRoundRect(
                        extended.chartExpense,
                        Offset(bounds.left + i * (bar + gap), bottom - height),
                        Size(bar, height),
                        CornerRadius(2.dp.toPx()),
                        alpha = if (i == values.lastIndex) 1f else 0.4f,
                    )
                }
            }
        }

        fun pastColumns(): List<MtTableColumn<BudgetRow>> = state.past.flatMapIndexed { i, month ->
            val short = monthShort(month)
            if (medium) {
                listOf(
                    MtTableColumn<BudgetRow>("past$i-spent", "$short, ушло", 78.dp, end = true, hint = { inFull(it.past[i]?.spent) }) {
                        amount(it.past[i]?.spent)
                    },
                )
            } else {
                listOfNotNull(
                    MtTableColumn<BudgetRow>(
                        "past$i-given", "$short: дали", if (extraLarge) 76.dp else 80.dp, end = true,
                        hint = { inFull(it.past[i]?.allocated) },
                    ) {
                        amount(it.past[i]?.allocated, color = muted)
                    },
                    MtTableColumn<BudgetRow>(
                        "past$i-spent", if (extraLarge) "потратили" else "ушло", 84.dp, end = true,
                        hint = { inFull(it.past[i]?.spent) },
                    ) {
                        amount(it.past[i]?.spent)
                    },
                    if (extraLarge) {
                        MtTableColumn<BudgetRow>(
                            "past$i-left", "осталось", 84.dp, end = true, hint = { inFull(it.past[i]?.available) },
                        ) {
                            val left = it.past[i]?.available
                            amount(left, color = if (left != null && left.amountMinor < 0) error else muted)
                        }
                    } else {
                        null
                    },
                )
            }
        }

        when {
            state.beforeStart -> listOfNotNull(name, allocated, spent, usual.takeUnless { medium })
            past -> listOf(name) + pastColumns() + listOfNotNull(allocated.takeIf { medium }, available)
            else -> listOfNotNull(
                name,
                MtTableColumn<BudgetRow>(
                    "carry", "С ${RuDates.genitive(state.month.minusMonth())}", width(84, 88, 100), end = true,
                    hint = { inFull(it.carryover) },
                ) { amount(it.carryover, color = muted) },
                allocated,
                spent,
                available,
                usual.takeUnless { medium },
                spark.takeIf { extraLarge },
            )
        }
    }
}

private const val MESSAGE_LENGTH = 40

/** Pasted cells in one line, short enough for a message. */
private fun inMessage(pasted: String): String {
    val line = pasted.split('\t', '\r', '\n').filter { it.isNotEmpty() }.joinToString(" ")
    return if (line.length <= MESSAGE_LENGTH) line else line.take(MESSAGE_LENGTH) + "\u2026"
}

/**
 * The field of «Распределено»; under it — what the typed change or expression comes to. Closed by anything but Esc with
 * a text that is no amount, it says so.
 */
@Composable
private fun AllocatedField(
    row: BudgetRow,
    digits: Int,
    onWrite: (BudgetRow, YearMonth, AllocationInput) -> Unit,
    onRejected: (BudgetRow, String) -> Unit,
) {
    // The month the field was opened in: the table may show another one by the time it writes.
    val month = remember { row.month }
    val opened = remember { AllocateEditor.seed(row.allocated, digits) }
    var text by remember { mutableStateOf(opened) }
    var cancelled by remember { mutableStateOf(false) }
    var refused by remember { mutableStateOf<String?>(null) }
    var height by remember { mutableIntStateOf(0) }
    val latestRow by rememberUpdatedState(row)
    DisposableEffect(Unit) {
        onDispose {
            val paste = refused
            when {
                cancelled -> Unit
                // The field does not hold the paste: it has to be told of on its own.
                paste != null -> onRejected(latestRow, inMessage(paste))
                text != opened && AllocationInput.parse(text, digits) == null -> onRejected(latestRow, text)
            }
        }
    }
    Box(Modifier.fillMaxSize().onSizeChanged { height = it.height }) {
        MtCellField(
            initial = opened,
            description = "Распределено: ${row.name}",
            onCommit = { typed ->
                text = typed
                val input = AllocationInput.parse(typed, digits)
                if (input != null) onWrite(row, month, input)
                input != null
            },
            end = true,
            arrowsMove = true,
            onText = { text = it },
            onCancel = { cancelled = true },
            onRefused = { refused = it },
        )
        val preview = allocationPreview(text, row.allocated, digits) ?: return@Box
        val colors = MonetaTheme.colors
        val gap = with(LocalDensity.current) { 4.dp.roundToPx() }
        Popup(alignment = Alignment.TopEnd, offset = IntOffset(0, height + gap)) {
            Text(
                withCurrencyGlyphs(preview),
                Modifier.background(colors.inverseSurface, RoundedCornerShape(7.dp)).padding(horizontal = 9.dp, vertical = 4.dp),
                style = MonetaTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = colors.inverseOnSurface,
                maxLines = 1,
            )
        }
    }
}
