package app.moneta.feature.analytics.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.ios.CapsuleButton
import app.moneta.core.designsystem.ios.FilterChip
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.GroupNote
import app.moneta.core.designsystem.ios.IosHero
import app.moneta.core.designsystem.ios.IosListRow
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.MenuAnchor
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.NativeSegments
import app.moneta.core.designsystem.ios.RowAvatar
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.SfSymbol
import app.moneta.core.designsystem.ios.SwitchRow
import app.moneta.core.designsystem.ios.WordsText
import app.moneta.core.designsystem.ios.sfSymbolOf
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.category.CategoryId
import app.moneta.feature.analytics.state.AnalyticsRefs

/** The scroll of the report: a finger that moves along a chart holds it. */
internal val LocalScrollLink = staticCompositionLocalOf<ScrollLink> { error("No report") }

internal enum class RowTone { Plain, Todo, Income, Picked, Alarm }

internal class ButtonUi(val title: String, val run: () -> Unit)

/** The round sign of a row; [symbol] — a name of SF Symbols. */
internal data class SignUi(val symbol: String, val color: CategoryColor)

internal fun AnalyticsRefs.sign(id: CategoryId?): SignUi = avatar(id).let { SignUi(sfSymbolOf(it.icon), it.color) }

/** A row of a report. [marker] — the passed part of the month on the bar, [alarm] — overspent, [picked] — `null` when the row is not a choice. */
internal data class RowUi(
    val key: String,
    val title: String,
    val amount: String? = null,
    val subtitle: String? = null,
    val second: String? = null,
    val secondName: String? = null,
    val sign: SignUi? = null,
    val fraction: Float? = null,
    val marker: Float? = null,
    val alarm: Boolean = false,
    val titleTone: RowTone = RowTone.Plain,
    val amountTone: RowTone = RowTone.Plain,
    val chevron: Boolean = false,
    val picked: Boolean? = null,
    /** A capsule at the end of the row. */
    val button: ButtonUi? = null,
    val onClick: (() -> Unit)? = null,
)

/** A line of a report. */
internal sealed interface ReportItem : LinkedItem {
    /** The month with the arrows; an arrow without an action is off. */
    data class Period(val label: String, val previous: (() -> Unit)?, val next: (() -> Unit)?, val choices: List<MenuChoice>, val unit: String = "месяц") : ReportItem {
        override val key = "period"
        override val height = 48f
    }

    data class Segments(override val key: String, val titles: List<String>, val selected: Int, val onSelect: (Int) -> Unit) : ReportItem {
        override val height = 52f
    }

    /** A choice from a menu; [on] — something narrower than all. */
    class Chip(override val key: String, val name: String, val value: String, val on: Boolean, val choices: List<MenuChoice>) : ReportItem {
        override val height = 52f
    }

    data class Hero(val caption: String, val amount: String, val notes: List<String> = emptyList(), val alarm: Boolean = false) : ReportItem {
        override val key = "hero"
        override val height = 100f
    }

    data class Header(override val key: String, val title: String, val total: String?) : ReportItem {
        override val height = 51f
    }

    data class Row(val ui: RowUi, val place: RowPlace) : ReportItem {
        override val key = ui.key
        override val height = 64f
    }

    /** Apart from [Row]: a month may have hundreds of them, and all are of one height. */
    data class Operation(val ui: RowUi, val place: RowPlace) : ReportItem {
        override val key = ui.key
        override val height = 64f
    }

    data class Switch(override val key: String, val title: String, val on: Boolean, val place: RowPlace, val subtitle: String? = null, val onChange: (Boolean) -> Unit) : ReportItem {
        override val height = 52f
    }

    data class Note(override val key: String, val text: String) : ReportItem {
        override val height = 40f
    }

    data class Gap(override val key: String, override val height: Float) : ReportItem

    /** A card with content of its own; with [title] and [onClick] — one of the summary. */
    class Card(override val key: String, override val height: Float, val title: String? = null, val onClick: (() -> Unit)? = null, val content: @Composable ColumnScope.() -> Unit) : ReportItem

    /** A line of the table «План и факт». */
    class Matrix(val ui: MatrixUi, val place: RowPlace, val onClick: (() -> Unit)?) : ReportItem {
        override val key = "matrix-${ui.id}"
        override val height = 44f
    }

    class Slides(override val key: String, val slides: List<@Composable () -> Unit>) : ReportItem {
        override val height = 480f
    }

    data class Empty(override val key: String, val symbol: String, val title: String, val button: String? = null, val onClick: () -> Unit = {}) : ReportItem {
        override val height = 380f
    }
}

@Composable
internal fun ReportItemView(item: ReportItem) = when (item) {
    is ReportItem.Period -> PeriodBar(item)
    is ReportItem.Segments -> NativeSegments(item.titles, item.selected, item.onSelect, Modifier.padding(horizontal = IosMetrics.Margin).padding(bottom = 16.dp))
    is ReportItem.Chip -> Row(Modifier.padding(horizontal = IosMetrics.Margin).padding(bottom = 8.dp)) { FilterChip(item.name, item.value, item.on, item.choices) }
    is ReportItem.Hero -> IosHero(item.caption, item.amount, notes = item.notes, alarm = item.alarm)
    is ReportItem.Header -> GroupHeader(item.title, item.total, item.total?.let(::spokenAmount))
    is ReportItem.Row -> ReportRow(item.ui, item.place)
    is ReportItem.Operation -> ReportRow(item.ui, item.place)
    is ReportItem.Switch -> GroupCell(item.place) { SwitchRow(item.title, item.on, item.subtitle, item.onChange) }
    is ReportItem.Note -> GroupNote(item.text)
    is ReportItem.Gap -> Spacer(Modifier.height(item.height.dp))
    is ReportItem.Card -> CardView(item)
    is ReportItem.Slides -> Slides(item.slides)
    is ReportItem.Matrix -> MatrixRow(item.ui, item.place, item.onClick)
    is ReportItem.Empty -> Column(
        Modifier.fillMaxWidth().heightIn(min = 380.dp).padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SfSymbol(item.symbol, 36f, IosTheme.colors.tertiary)
        WordsText(item.title, IosTheme.type.title3.copy(textAlign = TextAlign.Center), IosTheme.colors.label)
        item.button?.let { CapsuleButton(it, item.onClick, prominent = true) }
    }
}

@Composable
private fun RowTone.color() = IosTheme.colors.let {
    when (this) {
        RowTone.Plain -> it.label
        RowTone.Todo -> it.orange
        RowTone.Income -> it.income
        RowTone.Picked -> it.tint
        RowTone.Alarm -> it.red
    }
}

@Composable
private fun ReportRow(ui: RowUi, place: RowPlace) {
    val button = ui.button ?: return PlainRow(ui, place)
    val capsule = @Composable { modifier: Modifier -> CapsuleButton(button.title, button.run, modifier, small = true, wide = IosTheme.type.large) }
    GroupCell(place, separatorInset = if (ui.sign != null) IosMetrics.TextInset else IosMetrics.Margin) {
        if (IosTheme.type.large) {
            Column {
                PlainRow(ui, null)
                capsule(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { PlainRow(ui, null) }
                capsule(Modifier.padding(end = 16.dp))
            }
        }
    }
}

@Composable
private fun PlainRow(ui: RowUi, place: RowPlace?) = IosListRow(
    place,
    ui.title,
    ui.onClick,
    subtitle = ui.subtitle,
    amount = ui.amount,
    second = ui.second,
    secondName = ui.secondName,
    fraction = ui.fraction,
    marker = ui.marker,
    alarm = ui.alarm,
    chevron = ui.chevron,
    spokenAmount = ui.amount?.let { "${spokenAmount(it)}, выбрано" }.takeIf { ui.picked == true },
    titleColor = (if (ui.picked == true) RowTone.Picked else ui.titleTone).color(),
    amountColor = ui.amountTone.color(),
    sign = ui.sign?.let { sign ->
        { if (ui.picked == true) RowSymbol("checkmark.circle.fill") else RowAvatar(sign.symbol, IosTheme.colors.category(sign.color)) }
    },
)

@Composable
private fun RowSymbol(name: String) {
    if (!IosTheme.type.huge) Box(Modifier.size(IosMetrics.Avatar), contentAlignment = Alignment.Center) { SfSymbol(name, 24f, IosTheme.colors.tint) }
}

@Composable
private fun PeriodBar(item: ReportItem.Period) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Arrow("chevron.left", "Предыдущий ${item.unit}", item.previous)
        MenuAnchor("${item.unit.replaceFirstChar { it.uppercase() }}, ${item.label}", item.choices, Modifier.weight(1f, fill = false)) {
            Row(Modifier.heightIn(min = 44.dp).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                WordsText(item.label, IosTheme.type.headline, IosTheme.colors.label, Modifier.weight(1f, fill = false))
                SfSymbol("chevron.up.chevron.down", 11f, IosTheme.colors.tertiary, bold = true)
            }
        }
        Arrow("chevron.right", "Следующий ${item.unit}", item.next)
    }
}

@Composable
private fun Arrow(symbol: String, name: String, onClick: (() -> Unit)?) {
    Box(
        Modifier.size(44.dp).then(if (onClick == null) Modifier else Modifier.clickable(interactionSource = null, indication = null, onClick = onClick)).clearAndSetSemantics {
            contentDescription = name
            role = Role.Button
            if (onClick == null) disabled() else onClick { onClick(); true }
        },
        contentAlignment = Alignment.Center,
    ) { SfSymbol(symbol, 17f, if (onClick == null) IosTheme.colors.tertiary else IosTheme.colors.label, bold = true) }
}

@Composable
private fun CardView(item: ReportItem.Card) {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val open = item.onClick
    val press = if (open == null) Modifier else Modifier.clickable(touches, indication = null, role = Role.Button, onClick = open)
    GroupCell(RowPlace.Single, Modifier.padding(bottom = if (item.title == null) 0.dp else 14.dp)) {
        Column(
            Modifier.fillMaxWidth().then(press).background(if (pressed) IosTheme.colors.pressed else IosTheme.colors.cell).padding(IosMetrics.Margin),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (item.title != null) {
                Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    WordsText(item.title, IosTheme.type.headline, IosTheme.colors.label, Modifier.weight(1f))
                    if (open != null) SfSymbol("chevron.right", 13f, IosTheme.colors.tertiary, bold = true)
                }
            }
            item.content(this)
        }
    }
}
