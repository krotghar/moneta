package app.moneta.feature.budget.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.content.AlertContent
import app.moneta.core.designsystem.content.EnvelopeNoteLine
import app.moneta.core.designsystem.content.EnvelopeRowContent
import app.moneta.core.designsystem.content.FreeContent
import app.moneta.core.designsystem.content.MtEmpty
import app.moneta.core.designsystem.content.OperationRowContent
import app.moneta.core.designsystem.content.PlannedRowContent
import app.moneta.core.designsystem.content.SumLinesContent
import app.moneta.core.designsystem.content.freeColors
import app.moneta.core.designsystem.content.freeLabel
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.ios.BigAmount
import app.moneta.core.designsystem.ios.CapsuleButton
import app.moneta.core.designsystem.ios.FittedText
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.IosAvatar
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.WholeWords
import app.moneta.core.designsystem.ios.accessibility
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.feature.budget.ui.EXPECTED_TITLE
import app.moneta.feature.budget.ui.ExpectedRowContent
import app.moneta.feature.budget.ui.MonthTotals
import app.moneta.feature.budget.ui.expectedSubline

@Composable
internal fun Tone.color(): Color = IosTheme.colors.let {
    when (this) {
        Tone.Plain -> it.label
        Tone.Quiet -> it.secondary
        Tone.Over -> it.red
        Tone.Tint -> it.tint
        Tone.Good -> MonetaTheme.extendedColors.budgetOk
    }
}

@Composable
internal fun BudgetList(link: ScrollLink, items: List<BudgetItem>, state: LazyListState = rememberLazyListState()) {
    LinkedList(link, items, state = state, menu = { item ->
        when (item) {
            is BudgetItem.Envelope -> item.actions
            else -> emptyList()
        }
    }) {
        items(items, key = { it.key }, contentType = { it::class }) { BudgetItemView(it) }
    }
}

@Composable
private fun BudgetItemView(item: BudgetItem) = when (item) {
    is BudgetItem.Line -> LineRow(item.ui, item.place)
    is BudgetItem.Envelope -> EnvelopeCell(item)
    is BudgetItem.Alert -> Plate(item)
    is BudgetItem.Expected -> ExpectedCard(item)
    is BudgetItem.Link -> LinkCell(item)
    is BudgetItem.Header -> GroupHeader(item.title, item.total, color = if (item.planned) IosTheme.colors.planned else Color.Unspecified)
    is BudgetItem.Sums -> Sums(item)
    is BudgetItem.Operation -> MoneyCell(item.place, item.onClick, item.row.spoken()) {
        OperationRowContent(item.row, stacked = IosTheme.type.large, showAvatar = !IosTheme.type.huge)
    }
    is BudgetItem.Planned -> MoneyCell(item.place, item.onClick, item.row.spoken()) {
        PlannedRowContent(item.row, stacked = IosTheme.type.large, showAvatar = !IosTheme.type.huge)
    }
    is BudgetItem.Noted -> EnvelopeNoteLine(
        item.note,
        stacked = IosTheme.type.large,
        modifier = Modifier.padding(horizontal = 32.dp).padding(top = 8.dp, bottom = 4.dp),
    )
    is BudgetItem.Gap -> Spacer(Modifier.height(item.height.dp))
    is BudgetItem.Free -> FreeCard(item)
    is BudgetItem.Totals -> Totals(item)
    is BudgetItem.Hero -> Hero(item)
    is BudgetItem.Buttons -> ButtonRow(item.buttons)
    is BudgetItem.Toggle -> GroupHeader(item.title, null, expanded = item.open, onClick = item.onClick)
    is BudgetItem.Note -> IosText(
        item.text,
        IosTheme.type.footnote,
        IosTheme.colors.secondary,
        Modifier.padding(horizontal = 32.dp).padding(top = 8.dp, bottom = 12.dp),
    )
    is BudgetItem.Empty -> MtEmpty(item.symbol, item.title) {
        item.button?.let { CapsuleButton(it.title, it.run, prominent = true) }
    }
}

@Composable
private fun EnvelopeCell(item: BudgetItem.Envelope) {
    val huge = IosTheme.type.huge
    val child = item.kind == EnvelopeKind.Child
    // The line under a row starts where its name does; with the children, where their names do.
    val separator = when {
        huge -> IosMetrics.Margin
        child -> CHILD_SEPARATOR
        else -> IosMetrics.TextInset
    }
    GroupCell(item.place, separatorInset = separator) {
        Pressable(item.onClick, Modifier.spokenRow(item.spoken, item.actions, item.onClick)) {
            EnvelopeRowContent(
                row = item.row,
                stacked = IosTheme.type.large,
                modifier = Modifier
                    .heightIn(min = IosMetrics.RowHeight)
                    .padding(start = if (child) CHILD_START else IosMetrics.Margin, end = IosMetrics.Margin, top = 8.dp, bottom = 8.dp),
                showAvatar = !huge,
                expanded = item.expanded,
                onToggle = item.onToggle,
                chevron = item.chevron,
            )
        }
    }
}

private val CHILD_START = 32.dp
private val CHILD_SEPARATOR = 76.dp

@Composable
private fun Plate(item: BudgetItem.Alert) {
    val colors = MonetaTheme.colors
    val content = if (item.over) colors.onErrorContainer else IosTheme.colors.label
    val tint = if (item.over) colors.error else IosTheme.colors.orange
    Card(if (item.over) colors.errorContainer else IosTheme.colors.cell) {
        val click = item.onClick
        Box(
            Modifier
                .fillMaxWidth()
                .then(if (click == null) Modifier else Modifier.clickable(interactionSource = null, indication = null, onClick = click))
                .heightIn(min = IosMetrics.RowHeight)
                .padding(horizontal = IosMetrics.Margin, vertical = 8.dp)
                .spokenRow(item.spoken, listOfNotNull(item.button), click),
            contentAlignment = Alignment.CenterStart,
        ) {
            val button = item.button
            AlertContent(
                item.title, item.icon, tint,
                stacked = IosTheme.type.large,
                singleLine = item.singleLine,
                subtitle = item.subtitle,
                color = content,
                trailing = when {
                    button != null -> ({ CapsuleButton(button.title, button.run, small = true, tone = content) })
                    click == null -> ({})
                    else -> null
                },
            )
        }
    }
}

/** A card of its own: 16 from the edges, the corners of a group. */
@Composable
private fun Card(color: Color, content: @Composable () -> Unit) {
    Box(
        Modifier.padding(horizontal = IosMetrics.Margin).fillMaxWidth().clip(RoundedCornerShape(IosMetrics.Corner)).background(color),
    ) { content() }
}

@Composable
private fun ExpectedCard(item: BudgetItem.Expected) {
    val spoken = phrase(
        EXPECTED_TITLE, item.expected.total.shown(AmountSign.Plus), expectedSubline(item.expected),
    )
    GroupCell(RowPlace.Single) {
        Pressable(item.onClick, Modifier.spokenRow(spoken, onClick = item.onClick)) {
            ExpectedRowContent(
                item.expected,
                stacked = IosTheme.type.large,
                modifier = Modifier.heightIn(min = IosMetrics.RowHeight).padding(horizontal = IosMetrics.Margin, vertical = 8.dp),
                chevron = IosTheme.colors.tertiary,
            )
        }
    }
}

@Composable
private fun LinkCell(item: BudgetItem.Link) {
    val huge = IosTheme.type.huge
    val tint = IosTheme.colors.tint
    val inset = if (huge || item.symbol == null) IosMetrics.Margin else IosMetrics.TextInset
    GroupCell(item.place, separatorInset = inset) {
        Pressable(item.onClick, Modifier.spokenRow(item.title, onClick = item.onClick)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = IosMetrics.Margin, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val symbol = item.symbol
                if (!huge && symbol != null) {
                    Box(Modifier.size(IosMetrics.Avatar), contentAlignment = Alignment.Center) {
                        MtIcon(symbol, size = 20.dp, tint = tint)
                    }
                }
                WholeWords(item.title, IosTheme.type.body, tint)
            }
        }
    }
}

@Composable
internal fun LineRow(ui: LineUi, place: RowPlace) {
    val type = IosTheme.type
    val stacked = type.accessibility
    val inset = if (ui.sign != null && !stacked) IosMetrics.TextInset else IosMetrics.Margin
    val spoken = Modifier.spokenRow(ui.spoken, onClick = ui.onClick)
    GroupCell(place, separatorInset = inset) {
        Pressable(ui.onClick, spoken) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = IosMetrics.RowHeight).padding(horizontal = IosMetrics.Margin, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!stacked) ui.sign?.let { Sign(it) }
                Texts(ui, stacked)
                if (ui.checked) MtIcon("check", size = 20.dp, tint = IosTheme.colors.tint)
            }
        }
    }
}

/** As `PressableRow`, for a row of several lines: all of it darkens under the finger. */
@Composable
private fun Pressable(onClick: (() -> Unit)?, modifier: Modifier, content: @Composable () -> Unit) {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val press = if (onClick == null) Modifier else Modifier.clickable(touches, indication = null, onClick = onClick)
    Column(modifier.fillMaxWidth().then(press).background(if (pressed) IosTheme.colors.pressed else IosTheme.colors.cell)) { content() }
}

@Composable
internal fun Sign(sign: RowSign) {
    if (sign.color != null) {
        IosAvatar(sign.symbol, IosTheme.colors.category(sign.color))
    } else {
        Box(Modifier.size(IosMetrics.Avatar), contentAlignment = Alignment.Center) { MtIcon(sign.symbol, size = 24.dp, tint = sign.tone.color()) }
    }
}

/** The title with the value on the right; with a large text the value goes under the title. */
@Composable
private fun RowScope.Texts(ui: LineUi, stacked: Boolean) {
    val type = IosTheme.type
    val value = @Composable {
        if (ui.value.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                val style = type.body.tabular()
                if (stacked) BigAmount(ui.value, ui.valueTone.color(), least = 0f) else IosText(ui.value, style, ui.valueTone.color(), maxLines = 1)
            }
        }
    }
    Column(Modifier.weight(1f)) {
        if (stacked) ui.sign?.let { Sign(it) }
        WholeWords(ui.title, type.body, ui.titleTone.color())
        if (type.large) value()
    }
    if (!type.large) value()
}

@Composable
private fun Sums(item: BudgetItem.Sums) {
    val colors = IosTheme.colors
    val total = when {
        item.over -> item.total.copy(color = colors.red)
        item.planned -> item.total.copy(color = colors.planned)
        else -> item.total
    }
    // The awaited total stands under its rows by itself.
    if (item.planned) {
        SumLinesContent(item.lines, total, Modifier.padding(horizontal = 32.dp))
    } else {
        Card(colors.cell) {
            SumLinesContent(item.lines, total, Modifier.padding(horizontal = IosMetrics.Margin, vertical = 12.dp))
        }
    }
}

/** A row of money in a card of such rows. */
@Composable
private fun MoneyCell(place: RowPlace, onClick: (() -> Unit)?, spoken: String, content: @Composable () -> Unit) {
    val huge = IosTheme.type.huge
    GroupCell(place, separatorInset = if (huge) IosMetrics.Margin else IosMetrics.TextInset) {
        Pressable(onClick, Modifier.spokenRow(spoken, onClick = onClick)) {
            Box(
                Modifier.heightIn(min = IosMetrics.RowHeight).padding(horizontal = IosMetrics.Margin, vertical = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) { content() }
        }
    }
}

private val UNDER_BUTTON = 11.dp

/** The card of the free money; a touch of it shows what it is made of. */
@Composable
private fun FreeCard(item: BudgetItem.Free) {
    val (container, content) = freeColors(item.amount)
    val action = item.action
    val large = IosTheme.type.large
    val spoken = phrase("${freeLabel(item.amount)} ${item.amount.shown()}")
    Card(container) {
        Box(
            Modifier
                .fillMaxWidth()
                .clickable(interactionSource = null, indication = null, onClick = item.onClick)
                .spokenRow(spoken, listOfNotNull(action?.let { RowAction(it.title, "add", run = it.run) }), item.onClick)
                // The small button is pressed on more than it shows: that room is a part of the margin under it.
                .padding(start = IosMetrics.Margin, end = IosMetrics.Margin, top = IosMetrics.Margin, bottom = if (action == null || large) IosMetrics.Margin else UNDER_BUTTON),
        ) {
            FreeContent(
                item.amount,
                stacked = large,
                onAmount = item.onClick,
                action = action?.let {
                    {
                        // The prominent one is filled; another is a wash of what is written on the card.
                        CapsuleButton(
                            it.title, it.run, if (large) Modifier.fillMaxWidth() else Modifier, prominent = it.prominent, small = true,
                            wide = large, tone = if (it.prominent) Color.Unspecified else content,
                        )
                    }
                },
            )
        }
    }
}

/** The totals are read as one phrase. */
@Composable
private fun Totals(item: BudgetItem.Totals) {
    val spoken = phrase(*item.totals.map { "${it.first} ${it.second}" }.toTypedArray())
    MonthTotals(
        item.totals,
        stacked = IosTheme.type.large,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 16.dp, bottom = 14.dp).clearAndSetSemantics { contentDescription = spoken },
    )
}

@Composable
private fun Hero(item: BudgetItem.Hero) {
    val colors = IosTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp).clearAndSetSemantics { contentDescription = phrase("${item.label.orEmpty()} ${item.amount}".trim()) },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item.label?.let { WholeWords(it, IosTheme.type.subheadline, colors.secondary) }
        FittedText(item.amount, MonetaTheme.roles.hero, item.tone.color())
    }
}

/** Buttons side by side; one under another with a large text. */
@Composable
internal fun ButtonRow(buttons: List<ButtonUi>) {
    val edge = Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(bottom = 16.dp)
    if (IosTheme.type.large) {
        Column(edge, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons.forEach { CapsuleButton(it.title, it.run, Modifier.fillMaxWidth(), prominent = it.prominent, wide = true) }
        }
    } else {
        Row(edge, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons.forEach { CapsuleButton(it.title, it.run, Modifier.weight(1f), prominent = it.prominent, wide = true) }
        }
    }
}
