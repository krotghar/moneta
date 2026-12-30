package app.moneta.feature.budget.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.ios.BigAmount
import app.moneta.core.designsystem.ios.CapsuleButton
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.IosAvatar
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LevelBar
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.WholeWords
import app.moneta.core.designsystem.ios.accessibility
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.ios.tabular

internal const val OVER_SYMBOL = "error"

@Composable
internal fun Tone.color(): Color = IosTheme.colors.let {
    when (this) {
        Tone.Plain -> it.label
        Tone.Quiet -> it.secondary
        Tone.Over -> it.red
        Tone.Todo -> it.orange
        Tone.Income -> it.income
        Tone.Tint -> it.tint
    }
}

@Composable
internal fun BudgetList(link: ScrollLink, items: List<BudgetItem>, state: LazyListState = rememberLazyListState()) {
    LinkedList(link, items, state = state, menu = { item ->
        when (item) {
            is BudgetItem.Line -> item.ui.actions
            is BudgetItem.Envelope -> item.ui.actions
            else -> emptyList()
        }
    }) {
        items(items, key = { it.key }, contentType = { it::class }) { BudgetItemView(it) }
    }
}

@Composable
private fun BudgetItemView(item: BudgetItem) = when (item) {
    is BudgetItem.Line -> LineRow(item.ui, item.place)
    is BudgetItem.Envelope -> LineRow(item.ui, item.place)
    is BudgetItem.Header -> Header(item)
    is BudgetItem.Gap -> Spacer(Modifier.height(item.height.dp))
    is BudgetItem.Free -> FreeCard(item)
    is BudgetItem.Totals -> Totals(item)
    is BudgetItem.Hero -> Hero(item)
    is BudgetItem.Buttons -> ButtonRow(item.buttons)
    is BudgetItem.Toggle -> Toggle(item)
    is BudgetItem.Note -> IosText(
        item.text,
        IosTheme.type.footnote,
        IosTheme.colors.secondary,
        Modifier.padding(horizontal = 32.dp).padding(top = 8.dp, bottom = 12.dp),
    )
    is BudgetItem.Empty -> Column(
        Modifier.fillMaxWidth().heightIn(min = 440.dp).padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MtIcon(item.symbol, size = 48.dp, tint = IosTheme.colors.tertiary)
        WholeWords(item.title, IosTheme.type.title3.copy(textAlign = TextAlign.Center), IosTheme.colors.label)
        item.button?.let { CapsuleButton(it.title, it.run, prominent = true) }
    }
}

@Composable
internal fun LineRow(ui: LineUi, place: RowPlace) {
    val type = IosTheme.type
    val stacked = type.accessibility
    val inset = if (ui.sign != null && !stacked) IosMetrics.TextInset else IosMetrics.Margin
    val spoken = Modifier.spokenRow(ui.spoken, ui.actions + listOfNotNull(ui.button), ui.onClick)
    GroupCell(place, separatorInset = inset) {
        Pressable(ui.onClick, spoken) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = IosMetrics.RowHeight).padding(horizontal = IosMetrics.Margin, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!stacked) ui.sign?.let { Sign(it) }
                Texts(ui, stacked)
                if (ui.button != null && !type.large) CapsuleButton(ui.button.title, ui.button.run, small = true)
                if (ui.checked) MtIcon("check", size = 20.dp, tint = IosTheme.colors.tint)
                if (ui.chevron) Chevron()
            }
            ui.level?.let { LevelBar(it, ui.alarm, Modifier.padding(start = inset, end = IosMetrics.Margin, bottom = 10.dp)) }
            // With a large text the button has a line of its own.
            if (ui.button != null && type.large) {
                CapsuleButton(ui.button.title, ui.button.run, Modifier.fillMaxWidth().padding(start = inset, end = IosMetrics.Margin, bottom = 10.dp), small = true, wide = true)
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
internal fun Chevron() = MtIcon("chevron_right", size = 20.dp, tint = IosTheme.colors.tertiary)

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
                if (ui.alarm) MtIcon(OVER_SYMBOL, size = 16.dp, tint = IosTheme.colors.red)
                val style = (if (ui.valueBold || ui.alarm) type.headline else type.body).tabular()
                if (stacked) BigAmount(ui.value, ui.valueTone.color(), least = 0f) else IosText(ui.value, style, ui.valueTone.color(), maxLines = 1)
            }
        }
    }
    Column(Modifier.weight(1f)) {
        if (stacked) ui.sign?.let { Sign(it) }
        if (ui.overline.isNotEmpty()) WholeWords(ui.overline, type.subheadline, IosTheme.colors.secondary)
        WholeWords(ui.title, type.body, ui.titleTone.color())
        if (ui.subtitle.isNotEmpty()) WholeWords(ui.subtitle, type.subheadline.tabular(), ui.subtitleTone.color())
        if (type.large) value()
    }
    if (!type.large) value()
}

@Composable
private fun Header(item: BudgetItem.Header) {
    val open = item.onClick
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (open == null) Modifier else Modifier.clickable(interactionSource = null, indication = null, onClick = open))
            .padding(start = 32.dp, end = 32.dp, top = 22.dp, bottom = 7.dp)
            .clearAndSetSemantics {
                heading()
                contentDescription = phrase(item.title, item.total)
                if (open != null) {
                    role = Role.Button
                    onClick { open(); true }
                }
            },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            WholeWords(item.title, IosTheme.type.headline, IosTheme.colors.label, Modifier.weight(1f, fill = false))
            if (open != null) MtIcon("chevron_right", size = 20.dp, tint = IosTheme.colors.tertiary)
        }
        if (item.total != null && !IosTheme.type.accessibility) IosText(item.total, IosTheme.type.subheadline.tabular(), IosTheme.colors.secondary, maxLines = 1)
    }
}

@Composable
private fun FreeCard(item: BudgetItem.Free) {
    val colors = IosTheme.colors
    val large = IosTheme.type.large
    GroupCell(RowPlace.Single, Modifier.padding(bottom = 12.dp)) {
        Pressable(item.onClick, Modifier.spokenRow(phrase("${item.label} ${item.amount}"), listOf(RowAction(item.button.title, "add", run = item.button.run)), item.onClick)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                    IosText(item.label, IosTheme.type.subheadline, colors.secondary)
                    BigAmount(item.amount, if (item.short) colors.red else colors.label, least = 30f, symbol = OVER_SYMBOL.takeIf { item.short })
                }
                if (!large) CapsuleButton(item.button.title, item.button.run, small = true)
            }
            if (large) CapsuleButton(item.button.title, item.button.run, Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(bottom = 10.dp), small = true, wide = true)
        }
    }
}

/** Three totals in a line; one under another when a third of the width is not enough for a sum. */
@Composable
private fun Totals(item: BudgetItem.Totals) {
    val type = IosTheme.type
    val colors = IosTheme.colors
    val edge = Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 14.dp, bottom = 2.dp)
    if (type.large) {
        Column(edge) {
            item.totals.forEach { (title, amount) ->
                Column(Modifier.padding(bottom = 6.dp).clearAndSetSemantics { contentDescription = phrase("$title $amount") }) {
                    WholeWords(title, type.subheadline, colors.secondary)
                    BigAmount(amount, colors.label, least = 0f)
                }
            }
        }
        return
    }
    val style = type.subheadline.tabular().copy(fontWeight = FontWeight.SemiBold)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(edge) {
        // The three columns are of one size: the longest text decides it.
        val room = with(LocalDensity.current) { ((maxWidth - 16.dp) / 3).toPx() }
        fun fitted(texts: List<String>, style: TextStyle): TextStyle {
            val widest = texts.maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width }
            return if (widest > room) style.copy(fontSize = style.fontSize * (room * 0.98f / widest)) else style
        }
        val titles = remember(item.totals, style, room) { fitted(item.totals.map { it.first }, type.subheadline) }
        val amounts = remember(item.totals, style, room) { fitted(item.totals.map { it.second }, style) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item.totals.forEachIndexed { index, (title, amount) ->
                val side = when (index) {
                    0 -> Alignment.Start
                    item.totals.lastIndex -> Alignment.End
                    else -> Alignment.CenterHorizontally
                }
                Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = phrase("$title $amount") }, horizontalAlignment = side) {
                    IosText(title, titles, colors.secondary, maxLines = 1)
                    IosText(amount, amounts, colors.label, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Hero(item: BudgetItem.Hero) {
    val colors = IosTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp).clearAndSetSemantics { contentDescription = phrase("${item.label.orEmpty()} ${item.amount}".trim()) },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item.label?.let { WholeWords(it, IosTheme.type.subheadline, colors.secondary) }
        BigAmount(item.amount, if (item.over) colors.red else colors.label, least = 40f, symbol = OVER_SYMBOL.takeIf { item.over })
        item.level?.let { LevelBar(it, item.over, Modifier.padding(top = 6.dp)) }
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

@Composable
private fun Toggle(item: BudgetItem.Toggle) {
    val tint = IosTheme.colors.tint
    Row(
        Modifier
            .padding(start = 20.dp, end = 20.dp, top = 12.dp)
            .heightIn(min = 44.dp)
            .clickable(interactionSource = null, indication = null, onClick = item.onClick)
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = "${item.title}, ${if (item.open) "развёрнуто" else "свёрнуто"}"
                onClick { item.onClick(); true }
            },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(if (item.open) "expand_less" else "expand_more", size = 20.dp, tint = tint)
        WholeWords(item.title, IosTheme.type.subheadline, tint)
    }
}
