package app.moneta.feature.budget.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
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
import app.moneta.core.designsystem.ios.TypedAmountLine
import app.moneta.core.designsystem.ios.WholeWords
import app.moneta.core.designsystem.ios.bars
import app.moneta.core.designsystem.ios.growth
import app.moneta.core.designsystem.ios.reveal
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.AllocateGroupHeader
import app.moneta.feature.budget.state.AllocateRow
import app.moneta.feature.budget.state.AssignUiState
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.typedRows

/** A typed amount as the forms show it; an expression goes without the currency. */
internal class TypedUi(val text: String, currency: CurrencyCode) {
    val empty: Boolean = text == "0"
    val symbol: String? = currencySymbol(currency).takeUnless { text.any { it == '+' || it == '\u2212' } }
    val spoken: String = spokenAmount("$text ${currencySymbol(currency)}")
}

internal class ChipUi(val title: String, val run: () -> Unit)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(chips: List<ChipUi>) {
    if (chips.isEmpty()) return
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) { chips.forEach { QuickChip(it.title, it.run) } }
}

/** The amount of an envelope: what it becomes and what stays free follow the typed one. */
internal class EnvelopeFormUi(
    val caption: String,
    val amount: TypedUi,
    val free: FreeUi,
    val chips: List<ChipUi>,
    val left: LineUi,
    val buttons: List<ButtonUi>,
)

@Composable
internal fun EnvelopeForm(link: ScrollLink, ui: EnvelopeFormUi) {
    val colors = IosTheme.colors
    val centered = IosTheme.type.subheadline.tabular().copy(textAlign = TextAlign.Center)
    LinkedColumn(link) {
        Column(Modifier.padding(top = 8.dp, bottom = 24.dp)) {
            WholeWords(ui.caption, centered, colors.secondary, Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).clearAndSetSemantics {})
            TypedAmountLine(ui.amount.text, ui.amount.symbol, ui.amount.empty, "${ui.caption}, ${ui.amount.spoken}", Modifier.padding(horizontal = IosMetrics.Margin))
            WholeWords(
                "${ui.free.label}: ${ui.free.amount}",
                centered,
                if (ui.free.short) colors.red else colors.secondary,
                Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).clearAndSetSemantics { contentDescription = phrase("${ui.free.label} ${ui.free.amount}") },
            )
            Chips(ui.chips)
            Box(Modifier.padding(top = 14.dp, bottom = 14.dp)) { LineRow(ui.left, RowPlace.Single) }
            ButtonRow(ui.buttons)
        }
    }
}

internal class MoveFormUi(val amount: TypedUi, val chips: List<ChipUi>, val from: LineUi, val to: LineUi, val swap: () -> Unit)

@Composable
internal fun MoveForm(link: ScrollLink, ui: MoveFormUi) {
    LinkedColumn(link) {
        Column(Modifier.padding(top = 8.dp, bottom = 24.dp)) {
            TypedAmountLine(ui.amount.text, ui.amount.symbol, ui.amount.empty, "Сумма, ${ui.amount.spoken}", Modifier.padding(horizontal = IosMetrics.Margin))
            Chips(ui.chips)
            Box(Modifier.padding(top = 14.dp), contentAlignment = Alignment.Center) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LineRow(ui.from, RowPlace.Single)
                    LineRow(ui.to, RowPlace.Single)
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
        }
    }
}

/** A line of «Распределить». */
private sealed interface AssignItem : LinkedItem {
    data class Actions(override val key: String = "actions") : AssignItem {
        override val height = 52f
    }

    data class Title(override val key: String, val name: String) : AssignItem {
        override val height = 51f
    }

    data class Gap(override val key: String) : AssignItem {
        override val height = 22f
    }

    data class Row(override val key: String, val row: AllocateRow, val name: String, val place: RowPlace) : AssignItem {
        override val height = 52f
    }

    data object NewCategory : AssignItem {
        override val key = "new-category"
        override val height = 52f
    }
}

private val AllocateRow.key: String get() = "row-${categoryId.value}"

/** As in the month: a group is a titled card, the categories without a group share one. */
private fun assignItems(state: AssignUiState): List<AssignItem> = buildList {
    if (state.lastMonth != null || state.cover != null) add(AssignItem.Actions())
    val card = mutableListOf<Pair<AllocateRow, String>>()
    fun flush() {
        card.forEachIndexed { index, (row, name) -> add(AssignItem.Row(row.key, row, name, RowPlace.of(index, card.size))) }
        card.clear()
    }
    var plain = false
    val typed = state.budget.typedRows().map { it.categoryId }.toSet()
    state.budget.items.forEach { item ->
        when (item) {
            is AllocateGroupHeader -> {
                flush()
                add(AssignItem.Title("title-${item.categoryId.value}", item.name))
                plain = false
            }
            is AllocateRow -> when (item.role.takeUnless { it == EnvelopeRole.Pool && item.categoryId in typed } ?: EnvelopeRole.Plain) {
                EnvelopeRole.Pool -> {
                    flush()
                    add(AssignItem.Title("title-${item.categoryId.value}", item.name))
                    plain = false
                }
                EnvelopeRole.Child -> card += item to item.name
                EnvelopeRole.Plain -> {
                    if (!plain) {
                        flush()
                        add(AssignItem.Gap("gap-${item.categoryId.value}"))
                    }
                    card += item to item.name
                    plain = true
                }
            }
        }
    }
    flush()
    add(AssignItem.Gap("gap-new"))
    add(AssignItem.NewCategory)
    add(AssignItem.Gap("end"))
}

internal class AssignActions(
    val focus: (AllocateRow) -> Unit,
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
    var widest by remember { mutableStateOf(0f) }
    val growths = if (IosTheme.type.large) LargeRowGrowth else RowGrowth
    // The quick actions take another line or give it back as their words change.
    LaunchedEffect(state.focus, state.keypadShown, link.bars, quickLabels(state)) {
        if (focused < 0 || !state.keypadShown) return@LaunchedEffect
        // The keypad has not taken its room yet: the effect starts anew when it does.
        widest = maxOf(widest, link.bars)
        if (link.bars < widest - IOS_KEYPAD_HEIGHT / 2) return@LaunchedEffect
        repeat(2) { withFrameNanos {} }
        val fromTop = !touched && state.focus == first
        if (fromTop) {
            growth = (link.growth(list, density, growth.value, growths) { items[it] is AssignItem.Row } ?: 0f).dp
            repeat(2) { withFrameNanos {} }
        }
        link.reveal(focused, list, density, fromTop, onEdge = true)
        if (fromTop) {
            // A far row was reached by estimates; it is measured now.
            repeat(3) { withFrameNanos {} }
            link.reveal(focused, list, density, onEdge = true)
        }
    }
    LinkedList(link, items, state = list) {
        items(items, key = { it.key }, contentType = { it::class }) { item ->
            when (item) {
                is AssignItem.Actions -> BulkActions(state, actions)
                is AssignItem.Title -> GroupHeader(item.name, null)
                is AssignItem.Gap -> Box(Modifier.heightIn(min = 22.dp))
                is AssignItem.Row -> AssignRow(item, state, actions, growth)
                AssignItem.NewCategory -> LineRow(newCategoryRow(actions.addCategory), RowPlace.Single)
            }
        }
    }
}

private fun lastMonthLabel(state: AssignUiState): String? = state.lastMonth?.label?.replaceFirst(" · ", ": ")

private fun coverLabel(state: AssignUiState): String? = state.cover?.let {
    if (!it.enabled) return "Покрыть перерасход"
    val lacking = state.budget.typedRows().mapNotNull(AllocateRow::heldOverspending).sum(state.budget.mainCurrency)
    "Покрыть перерасход: ${AllocateEditor.plain(lacking)}"
}

private fun quickLabels(state: AssignUiState): List<String> = listOfNotNull(lastMonthLabel(state), coverLabel(state))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BulkActions(state: AssignUiState, actions: AssignActions) {
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        state.lastMonth?.let { QuickChip(lastMonthLabel(state).orEmpty(), actions.lastMonth, enabled = it.enabled, filled = true) }
        state.cover?.let {
            QuickChip(coverLabel(state).orEmpty(), actions.cover, enabled = it.enabled, filled = true)
        }
    }
}

/** How much a row gives or takes, in points, for the keypad to begin between two rows. */
private val RowGrowth = -6f..6f
private val LargeRowGrowth = -10f..10f

private val FieldWidth = 104.dp
private val LeftWidth = 92.dp

@Composable
private fun AssignRow(item: AssignItem.Row, state: AssignUiState, actions: AssignActions, growth: Dp) {
    val row = item.row
    val type = IosTheme.type
    val field = state.fieldText(row)
    val over = row.held.amountMinor < 0
    val left = row.held.shown()
    val focused = row.categoryId == state.focus && state.keypadShown
    val currency = currencySymbol(row.held.currency)
    // In a row of two lines the room between them changes too.
    val between = if (type.large) growth * 0.3f else 0.dp
    GroupCell(item.place) {
        val touch = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = null, indication = null) { actions.focus(row) }
            .heightIn(min = IosMetrics.RowHeight + growth)
            .padding(horizontal = IosMetrics.Margin, vertical = 6.dp + (growth - between) / 2)
            .clearAndSetSemantics {
                role = Role.Button
                selected = focused
                contentDescription = phrase(item.name, "распределено $field $currency", if (over) "перерасход ${(-row.held).shown()}" else "осталось $left")
                onClick { actions.focus(row); true }
            }
        val leftText = @Composable { modifier: Modifier ->
            val color = if (over) Tone.Over else if (row.held.isZero) Tone.Quiet else Tone.Plain
            FittedText(left, if (over) type.headline.fontWeight else null, color, modifier)
        }
        if (type.large) {
            Column(touch, verticalArrangement = Arrangement.spacedBy(6.dp + between)) {
                WholeWords(item.name, type.body, IosTheme.colors.label)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Field(field, focused, Modifier.weight(1f))
                    leftText(Modifier.weight(1f))
                }
            }
        } else {
            Row(touch, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                WholeWords(item.name, type.body, IosTheme.colors.label, Modifier.weight(1f))
                Field(field, focused, Modifier.width(FieldWidth))
                leftText(Modifier.width(LeftWidth))
            }
        }
    }
}

@Composable
private fun RowScope.Field(text: String, focused: Boolean, modifier: Modifier) {
    val colors = IosTheme.colors
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (focused) colors.tint.copy(alpha = 0.12f) else colors.fill)
            .then(if (focused) Modifier.border(2.dp, colors.tint, shape) else Modifier)
            .heightIn(min = 36.dp)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterEnd,
    ) { FittedText(text, null, Tone.Plain, Modifier.fillMaxWidth()) }
}

/** One line at the end of a column: a long sum gets smaller, it is never cut. */
@Composable
private fun FittedText(text: String, weight: FontWeight?, tone: Tone, modifier: Modifier) {
    val style = IosTheme.type.body.tabular().copy(color = tone.color(), textAlign = TextAlign.End)
    BasicText(
        text,
        modifier,
        style = if (weight != null) style.copy(fontWeight = weight) else style,
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
    )
}
