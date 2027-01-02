package app.moneta.feature.budget.ios

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.PaddingValues
import app.moneta.feature.budget.ui.MoveEndContent
import app.moneta.feature.budget.ui.FreePlateUi
import app.moneta.feature.budget.ui.FreePlateContent
import app.moneta.feature.budget.ui.EnvelopeName
import app.moneta.feature.budget.ui.EnvelopeField
import app.moneta.feature.budget.ui.AvailableAfterContent
import app.moneta.feature.budget.ui.AFTER_EDIT_TITLE
import app.moneta.feature.budget.state.QuickFill
import app.moneta.feature.budget.state.MoveEndUi
import app.moneta.core.model.money.Money
import app.moneta.core.model.category.CategoryId
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.ios.inCards
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.ios.amountSize
import app.moneta.core.designsystem.ios.IosEnds
import app.moneta.core.designsystem.ios.IosAmountRow
import app.moneta.core.designsystem.ios.IosAmountNumber
import app.moneta.core.designsystem.ios.IosAmountCard
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.BreakdownAlert
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.ios.CardPart
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.IOS_KEYPAD_HEIGHT
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedColumn
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.QuickChip
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.bars
import app.moneta.core.designsystem.ios.fit
import app.moneta.core.designsystem.ios.holds
import app.moneta.core.designsystem.ios.reveal
import app.moneta.core.designsystem.ios.rest
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.model.money.CurrencyCode
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.AllocateGroupHeader
import app.moneta.feature.budget.state.AllocateRow
import app.moneta.feature.budget.state.AssignUiState
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.typedRows

/** The card of the amount typed on the keypad of a form; [end] stands at the right of [label]. */
internal class AmountUi(val label: String, val end: String?, val value: String, currency: CurrencyCode) {
    val empty: Boolean = value == "0"
    val currencyText: String = "${currencySymbol(currency)} ${currency.value}"
    val spoken: String = listOfNotNull(label, spokenAmount("$value ${currencySymbol(currency)}"), end?.let(::spokenAmount)).joinToString(", ")
}

internal class ChipUi(val title: String, val symbol: String? = null, val run: () -> Unit)

private const val AMOUNT_SIZE = 38f

private val CardPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)

@Composable
private fun AmountCard(ui: AmountUi) {
    val colors = IosTheme.colors
    val small = IosTheme.type.subheadline.tabular()
    val size = IosTheme.type.amountSize(AMOUNT_SIZE)
    IosAmountCard(vertical = 10.dp, Modifier.padding(horizontal = IosMetrics.Margin)) {
        IosEnds(ui.label, ui.end, false, small, small, colors.secondary)
        IosAmountRow(size, currency = { IosText(ui.currencyText, small.copy(fontWeight = FontWeight.Medium), colors.secondary, maxLines = 1) }) {
            IosAmountNumber(ui.value, ui.value.length, focused = true, size, if (ui.empty) colors.tertiary else colors.label, ui.spoken)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(chips: List<ChipUi>) {
    if (chips.isEmpty()) return
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = chipLines,
    ) { chips.forEach { QuickChip(it.title, it.run, symbol = it.symbol) } }
}

/** Between the lines of chips: a chip of a large text is higher than its touch, the lines would meet. */
private val chipLines: Arrangement.Vertical
    @Composable get() = Arrangement.spacedBy(if (IosTheme.type.large) 8.dp else 0.dp)

/** A card of its own: 16 from the edges, the corners of a group. */
private fun Modifier.formCard(color: Color): Modifier =
    padding(horizontal = IosMetrics.Margin).fillMaxWidth().clip(RoundedCornerShape(IosMetrics.Corner)).background(color)

/** The amount of an envelope: what it becomes and what happens to the free money follow the typed one. */
internal class EnvelopeFormUi(
    val amount: AmountUi,
    val chips: List<ChipUi>,
    val plate: FreePlateUi,
    val formula: String,
    val available: Money,
    val open: () -> Unit,
)

@Composable
internal fun EnvelopeForm(link: ScrollLink, ui: EnvelopeFormUi) {
    val colors = IosTheme.colors
    LinkedColumn(link) {
        Column(Modifier.padding(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AmountCard(ui.amount)
            Chips(ui.chips)
            val plate = if (ui.plate.short) MonetaTheme.colors.errorContainer else colors.cell
            FreePlateContent(ui.plate, Modifier.formCard(plate).padding(CardPadding))
            val spoken = phrase(AFTER_EDIT_TITLE, ui.available.shown(), ui.formula)
            AvailableAfterContent(
                ui.formula,
                ui.available,
                chevron = colors.tertiary,
                modifier = Modifier
                    .formCard(colors.cell)
                    .clickable(interactionSource = null, indication = null, onClick = ui.open)
                    .padding(CardPadding)
                    .spokenRow(spoken, onClick = ui.open),
                stacked = IosTheme.type.large,
            )
        }
    }
}

internal class MoveSideUi(val label: String, val end: MoveEndUi?, val after: Money?, val open: () -> Unit)

internal class MoveFormUi(
    val from: MoveSideUi,
    val to: MoveSideUi,
    val amount: AmountUi,
    val chips: List<ChipUi>,
    val warning: String?,
    val swap: () -> Unit,
)

@Composable
private fun MoveSide(ui: MoveSideUi) {
    val colors = IosTheme.colors
    val spoken = phrase(
        "${ui.label}: ${ui.end?.name ?: "Выбрать"}",
        ui.end?.available?.shown(),
        ui.after?.takeIf { it != ui.end?.available }?.let { "станет ${it.shown()}" },
    )
    MoveEndContent(
        ui.label,
        ui.end,
        ui.after,
        chevron = colors.tertiary,
        modifier = Modifier
            .formCard(colors.cell)
            .clickable(interactionSource = null, indication = null, onClick = ui.open)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .spokenRow(spoken, onClick = ui.open),
        stacked = IosTheme.type.large,
    )
}

@Composable
internal fun MoveForm(link: ScrollLink, ui: MoveFormUi) {
    LinkedColumn(link) {
        Column(Modifier.padding(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MoveSide(ui.from)
                    MoveSide(ui.to)
                }
                Box(
                    Modifier
                        .size(44.dp)
                        .clickable(interactionSource = null, indication = null, onClick = ui.swap)
                        .clearAndSetSemantics {
                            role = Role.Button
                            contentDescription = "Поменять местами"
                            onClick { ui.swap(); true }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(36.dp).shadow(3.dp, CircleShape).background(IosTheme.colors.cell, CircleShape), contentAlignment = Alignment.Center) {
                        MtIcon("swap_vert", size = 20.dp, tint = IosTheme.colors.label)
                    }
                }
            }
            AmountCard(ui.amount)
            Chips(ui.chips)
            ui.warning?.let { BreakdownAlert(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, icon = MtIcons.WARNING) }
        }
    }
}

/** A line of «Распределить». */
private sealed interface AssignItem : LinkedItem {
    data class Actions(override val key: String = "actions") : AssignItem {
        override val height = 52f
    }

    data class Gap(override val key: String, override val height: Float = CARD_GAP) : AssignItem

    /** The first row of the card of a group: its money has no field. */
    data class Group(
        override val key: String,
        val name: String,
        val visual: CategoryVisual,
        val caption: String,
        val over: Boolean,
        val place: RowPlace,
    ) : AssignItem {
        override val height = ROW_HEIGHT
    }

    data class Row(override val key: String, val row: AllocateRow, val child: Boolean, val place: RowPlace) : AssignItem {
        override val height = ROW_HEIGHT
    }

    /** The quick amounts of the row over them, in the same card. */
    data class Chips(override val key: String, val fills: List<QuickFill>, val place: RowPlace) : AssignItem {
        override val height = 8f + 44f * fills.size
    }

    data object NewCategory : AssignItem {
        override val key = "new-category"
        override val height = 52f
    }
}

private const val ROW_HEIGHT = 56f
private const val CARD_GAP = 12f

private typealias AssignEntry = (RowPlace) -> AssignItem

/** As in the month: a group is a card with its own row first, neighbours without a group share a card. */
private fun assignItems(state: AssignUiState): List<AssignItem> = buildList {
    if (state.lastMonth != null || state.cover != null) add(AssignItem.Actions())
    val parts = mutableListOf<CardPart<AssignItem>>()
    fun row(row: AllocateRow, child: Boolean): List<AssignEntry> {
        val key = "row-${row.categoryId.value}"
        val field: AssignEntry = { place -> AssignItem.Row(key, row, child, place) }
        if (row.categoryId != state.focus || !state.keypadShown) return listOf(field)
        val fills = AllocateEditor.quickFills(row, state.budget.previousMonth)
        return if (fills.isEmpty()) listOf(field) else listOf(field, { place -> AssignItem.Chips("chips-$key", fills, place) })
    }
    fun group(id: CategoryId, name: String, visual: CategoryVisual, total: Money, overspending: Money?) {
        val caption = AllocateEditor.groupCaption(total, overspending)
        parts += CardPart(own = true, listOf({ place -> AssignItem.Group("group-${id.value}", name, visual, caption, overspending != null, place) }))
    }
    val typed = state.budget.typedRows().map { it.categoryId }.toSet()
    state.budget.items.forEach { item ->
        when (item) {
            is AllocateGroupHeader -> group(item.categoryId, item.name, item.visual, item.total, null)
            is AllocateRow -> when {
                item.categoryId !in typed -> group(item.categoryId, item.name, item.visual, item.groupTotal ?: item.allocated, item.heldOverspending)
                item.role == EnvelopeRole.Child -> {
                    val group = parts.removeLastOrNull()
                    parts += CardPart(own = true, group?.rows.orEmpty() + row(item, child = true))
                }
                else -> parts += CardPart(own = false, row(item, child = false))
            }
        }
    }
    parts.inCards().forEach { card ->
        add(AssignItem.Gap("gap-${card.first().key}"))
        addAll(card)
    }
    add(AssignItem.Gap("gap-new"))
    add(AssignItem.NewCategory)
    add(AssignItem.Gap("end", 22f))
}

internal class AssignActions(
    val focus: (AllocateRow) -> Unit,
    val fill: (Money) -> Unit,
    val lastMonth: () -> Unit,
    val cover: () -> Unit,
    val addCategory: () -> Unit,
)

@Composable
internal fun AssignList(link: ScrollLink, state: AssignUiState, actions: AssignActions) {
    val items = remember(state) { assignItems(state) }
    val list = rememberLazyListState()
    val density = LocalDensity.current
    val focused = items.indexOfFirst { it is AssignItem.Row && it.row.categoryId == state.focus }
    val first = remember { state.focus }
    // A touch of the list hides the keypad: from then on the list stands where it was left.
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(state.keypadShown) { if (!state.keypadShown) touched = true }
    var growth by remember { mutableStateOf(0.dp) }
    var spread by remember { mutableStateOf(0.dp) }
    var widest by remember { mutableStateOf(0f) }
    val large = IosTheme.type.large
    // What changes the heights by the row in focus: a quick amount comes or goes, its caption takes another line.
    val fills = (items.getOrNull(focused + 1) as? AssignItem.Chips)?.fills?.size ?: 0
    val typed = (items.getOrNull(focused) as? AssignItem.Row)?.row?.let { state.fieldText(it) + AllocateEditor.caption(it) }
    // The quick actions take another line or give it back as their words change.
    LaunchedEffect(state.focus, state.keypadShown, link.bars, quickLabels(state), fills, typed) {
        if (focused < 0 || !state.keypadShown) return@LaunchedEffect
        // The keypad has not taken its room yet: the effect starts anew when it does.
        widest = maxOf(widest, link.bars)
        if (link.bars < widest - IOS_KEYPAD_HEIGHT / 2) return@LaunchedEffect
        repeat(3) { withFrameNanos {} }
        val fromTop = !touched && state.focus == first
        // The quick amounts under the row come with it; the row wins when the room is not enough for both.
        val both = items.getOrNull(focused + 1) is AssignItem.Chips && link.holds(list, density, focused, focused + 1)
        val last = if (both) focused + 1 else focused
        val free = { index: Int -> items[index] is AssignItem.Gap }
        if (fromTop) {
            // Twice: the second time by the rows measured after the first.
            var fitted = false
            for (pass in 0..1) {
                val fit = link.fit(
                    list, density, last, growth.value, spread.value,
                    maxGrow = if (large) LARGE_ROW_GROWTH else ROW_GROWTH,
                    maxSpread = if (large) LARGE_SPREAD else SPREAD,
                    grows = { items[it] is AssignItem.Row || items[it] is AssignItem.Group },
                    spreads = { items[it] is AssignItem.Gap || items[it] is AssignItem.Chips },
                    free = free,
                )
                fitted = fit != null
                if (fit == null) break
                growth = fit.grow.dp
                spread = fit.spread.dp
                link.reveal(0, list, density, fromTop = true, margin = 0f)
                repeat(3) { withFrameNanos {} }
            }
            if (fitted) return@LaunchedEffect
            growth = 0.dp
            spread = 0.dp
            repeat(3) { withFrameNanos {} }
        }
        // The list scrolls instead. Twice: a far row was reached by estimates, it is measured now.
        repeat(2) {
            link.rest(list, density, focused, last, fromTop, free)
            repeat(3) { withFrameNanos {} }
        }
    }
    LinkedList(link, items, state = list) {
        items(items, key = { it.key }, contentType = { it::class }) { item ->
            when (item) {
                is AssignItem.Actions -> BulkActions(state, actions)
                is AssignItem.Gap -> Box(Modifier.heightIn(min = item.height.dp + spread))
                is AssignItem.Group -> AssignGroup(item, growth)
                is AssignItem.Row -> AssignRow(item, state, actions, growth)
                is AssignItem.Chips -> AssignChips(item, actions, spread)
                AssignItem.NewCategory -> LineRow(newCategoryRow(actions.addCategory), RowPlace.Single)
            }
        }
    }
}

private fun quickLabels(state: AssignUiState): List<String> = listOfNotNull(state.lastMonth?.label, state.cover?.label)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BulkActions(state: AssignUiState, actions: AssignActions) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = chipLines,
    ) {
        state.lastMonth?.let { QuickChip(it.label, actions.lastMonth, enabled = it.enabled, filled = true) }
        state.cover?.let { QuickChip(it.label, actions.cover, enabled = it.enabled, filled = true) }
    }
}

/** How much higher a row, and then a space, may be, in points, for the keypad to begin between two rows. */
private const val ROW_GROWTH = 12f
private const val LARGE_ROW_GROWTH = 16f
private const val SPREAD = 12f
private const val LARGE_SPREAD = 16f

private val ChildStart = 32.dp
private val ChildSeparator = 76.dp
private const val FOCUS_ALPHA = 0.45f

/** The fill of iOS is translucent by itself: [part] of it, not in place of it. */
private fun Color.faded(part: Float): Color = copy(alpha = alpha * part)

@Composable
private fun AssignGroup(item: AssignItem.Group, growth: Dp) {
    GroupCell(item.place, separatorInset = if (IosTheme.type.huge) IosMetrics.Margin else IosMetrics.TextInset) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = ROW_HEIGHT.dp + growth)
                .padding(horizontal = IosMetrics.Margin, vertical = 6.dp + growth / 2)
                .spokenRow(phrase(item.name, item.caption), onClick = null),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!IosTheme.type.huge) CategoryAvatar(item.visual.icon, item.visual.color, size = 32.dp, iconSize = 18.dp)
            EnvelopeName(item.name, item.caption, item.over, Modifier.weight(1f), strong = true, stacked = IosTheme.type.large)
        }
    }
}

@Composable
private fun AssignRow(item: AssignItem.Row, state: AssignUiState, actions: AssignActions, growth: Dp) {
    val row = item.row
    val huge = IosTheme.type.huge
    val large = IosTheme.type.large
    val text = state.fieldText(row)
    val focused = row.categoryId == state.focus && state.keypadShown
    val caption = AllocateEditor.caption(row)
    val uncategorized = row.categoryId == CategoryId.UNCATEGORIZED
    val chips = focused && AllocateEditor.quickFills(row, state.budget.previousMonth).isNotEmpty()
    val separator = when {
        huge -> IosMetrics.Margin
        item.child -> ChildSeparator
        else -> IosMetrics.TextInset
    }
    GroupCell(item.place, separatorInset = separator, separated = !chips) {
        val touch = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = null, indication = null) { actions.focus(row) }
            .background(if (focused) MonetaTheme.colors.secondaryContainer.faded(FOCUS_ALPHA) else Color.Transparent)
            .heightIn(min = ROW_HEIGHT.dp + growth)
            .padding(start = if (item.child) ChildStart else IosMetrics.Margin, end = IosMetrics.Margin, top = 6.dp + growth / 2, bottom = 6.dp + growth / 2)
            .clearAndSetSemantics {
                role = Role.Button
                selected = focused
                contentDescription = phrase(row.name, "распределено $text ${currencySymbol(row.allocated.currency)}", caption)
                onClick { actions.focus(row); true }
            }
        val name = @Composable { modifier: Modifier ->
            Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!huge) {
                    CategoryAvatar(
                        if (uncategorized) "block" else row.visual.icon,
                        if (uncategorized) CategoryColor.Graphite else row.visual.color,
                        size = 32.dp,
                        iconSize = 18.dp,
                    )
                }
                EnvelopeName(row.name, caption, AllocateEditor.captionIsOver(row), Modifier.weight(1f), stacked = large)
            }
        }
        val zero = text == "0"
        if (large) {
            Column(touch, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                name(Modifier.fillMaxWidth())
                EnvelopeField(text, zero, focused, Modifier.fillMaxWidth())
            }
        } else {
            Row(touch, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                name(Modifier.weight(1f))
                EnvelopeField(text, zero, focused)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssignChips(item: AssignItem.Chips, actions: AssignActions, spread: Dp) {
    GroupCell(item.place) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin, vertical = 4.dp + spread / 2),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = chipLines,
        ) { item.fills.forEach { fill -> QuickChip(fill.label, { actions.fill(fill.value) }, filled = true) } }
    }
}
