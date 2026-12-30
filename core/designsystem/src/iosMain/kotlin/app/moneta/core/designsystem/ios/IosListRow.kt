package app.moneta.core.designsystem.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.CategoryColor
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/**
 * The row of a list: the sign, the name with a line under it, the amount on the right with a line of its own, and a bar
 * over the width of the text. With a large text the amounts go under the name. [fraction] — the filled part of the bar,
 * [marker] — a mark on the bar, [alarm] — too much is spent: the amount and the bar are red, with a sign.
 * [chevron] — the row leads deeper; [place] is `null` when the row lies in a cell of its own already. VoiceOver reads the row
 * as one phrase.
 */
@Composable
fun IosListRow(
    place: RowPlace?,
    title: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    amount: String? = null,
    second: String? = null,
    /** What [second] is, when only its place says so: for VoiceOver, and for a large text, where it goes under the rest. */
    secondName: String? = null,
    fraction: Float? = null,
    marker: Float? = null,
    alarm: Boolean = false,
    chevron: Boolean = false,
    titleColor: Color = IosTheme.colors.label,
    subtitleColor: Color = IosTheme.colors.secondary,
    amountColor: Color = IosTheme.colors.label,
    actions: List<RowAction> = emptyList(),
    /** What VoiceOver says for [amount] that is a bare number. */
    spokenAmount: String? = null,
    sign: (@Composable () -> Unit)? = null,
) {
    val type = IosTheme.type
    val colors = IosTheme.colors
    val spoken = listOfNotNull(title, spokenAmount ?: amount?.let(::spokenAmount), "перерасход".takeIf { alarm }, second?.let { listOfNotNull(secondName, spokenAmount(it)).joinToString(" ") }, subtitle?.let(::spokenAmount)?.replace("\n", ", ")).joinToString(", ")
    val row = @Composable {
        PressableRow(onClick, Modifier.spokenRow(spoken, actions, onClick)) {
            if (!type.huge) sign?.invoke()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        WordsText(title, type.body, titleColor)
                        if (subtitle != null) WordsText(subtitle, type.subheadline.tabular(), subtitleColor)
                        if (type.large) {
                            if (amount != null) AlarmRow(alarm) { FittedText(amount, type.body.tabular(), if (alarm) colors.red else amountColor) }
                            if (second != null) WordsText(listOfNotNull(secondName, second).joinToString(" "), type.subheadline.tabular(), colors.secondary)
                        }
                    }
                    if (!type.large && amount != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            AlarmRow(alarm) { IosText(amount, type.body.tabular(), if (alarm) colors.red else amountColor, maxLines = 1) }
                            if (second != null) IosText(second, type.subheadline.tabular(), colors.secondary, maxLines = 1)
                        }
                    }
                }
                if (fraction != null) IosBar(fraction, marker = marker, alarm = alarm)
            }
            if (chevron) MtIcon("chevron_right", size = 20.dp, tint = colors.tertiary)
        }
    }
    if (place == null) row() else GroupCell(place, modifier, separatorInset = if (sign != null) IosMetrics.TextInset else IosMetrics.Margin) { row() }
}

/** An amount is never cut short: it gets smaller. */
@Composable
fun FittedText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) = BasicText(
    text,
    modifier,
    style.copy(color = color),
    maxLines = 1,
    softWrap = false,
    autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
)

/** Red alone does not say it: a sign stands before the amount. */
@Composable
private fun AlarmRow(alarm: Boolean, amount: @Composable () -> Unit) {
    if (!alarm) return amount()
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        MtIcon("error", size = 16.dp, tint = IosTheme.colors.red)
        amount()
    }
}

/** How much of the whole is there; the row or the block says it in words. [marker] — a mark over the bar, such as the passed part of a month. */
@Composable
fun IosBar(fraction: Float, modifier: Modifier = Modifier, marker: Float? = null, alarm: Boolean = false) {
    val colors = IosTheme.colors
    val mark = colors.label
    Box(
        modifier.fillMaxWidth().height(4.dp).drawWithContent {
            drawContent()
            if (marker != null) {
                val x = (size.width * marker.coerceIn(0f, 1f)).coerceIn(1.dp.toPx(), size.width - 1.dp.toPx())
                drawLine(mark, Offset(x, -3.dp.toPx()), Offset(x, size.height + 3.dp.toPx()), 2.dp.toPx())
            }
        },
    ) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(colors.fill)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).clip(CircleShape).background(if (alarm) colors.red else colors.tint))
        }
    }
}

/** The figure a screen is about, under its large title: [caption] over it, [notes] and a bar below. */
@Composable
fun IosHero(caption: String, amount: String, modifier: Modifier = Modifier, alarm: Boolean = false, fraction: Float? = null, notes: List<String> = emptyList()) {
    val colors = IosTheme.colors
    val type = IosTheme.type
    Column(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp).clearAndSetSemantics {
            contentDescription = (listOf(caption, spokenAmount(amount)) + notes.map(::spokenAmount)).joinToString(", ")
        },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        WordsText(caption, type.subheadline, colors.secondary)
        FittedText(amount, IosHeroStyle.Large, if (alarm) colors.red else colors.label)
        if (fraction != null) IosBar(fraction, Modifier.padding(top = 6.dp, bottom = 4.dp))
        notes.forEach { WordsText(it, type.subheadline.tabular(), colors.secondary) }
    }
}

/** The large figures. They grow with the text only once it has outgrown them, and never past the width of the screen. */
object IosHeroStyle {
    val Large: TextStyle @Composable get() = style(34f)
    val Medium: TextStyle @Composable get() = style(28f)

    @Composable
    private fun style(size: Float): TextStyle {
        val grown = maxOf(size, IosTheme.type.body.fontSize.value * 1.2f)
        return TextStyle(fontSize = grown.sp, lineHeight = (grown * 1.2f).sp, fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp).tabular()
    }
}

/** The first letter of a name in the circle of a person; none at the accessibility sizes, as [RowAvatar]. */
@Composable
fun LetterAvatar(letter: String, color: CategoryColor) {
    if (IosTheme.type.huge) return
    val ink = IosTheme.colors.category(color)
    Box(Modifier.size(IosMetrics.Avatar).background(ink.copy(alpha = IosColors.CIRCLE_ALPHA), CircleShape), contentAlignment = Alignment.Center) {
        IosText(letter, TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), ink)
    }
}

/** A quiet line between or after the groups. */
@Composable
fun GroupNote(text: String, modifier: Modifier = Modifier, color: Color = IosTheme.colors.secondary) = WordsText(
    text,
    IosTheme.type.footnote.tabular(),
    color,
    modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp, bottom = 4.dp).clearAndSetSemantics { contentDescription = spokenAmount(text) },
)

/** «Сегодня», «Вчера», «22 декабря, вт», with a year unless it is this one. */
fun iosDayTitle(date: LocalDate, today: LocalDate): String = when {
    date == today -> "Сегодня"
    date == today.minus(DatePeriod(days = 1)) -> "Вчера"
    date.year == today.year -> RuDates.dayWithWeekday(date)
    else -> "${RuDates.dayMonth(date)} ${date.year}, ${RuDates.weekdayShort(date.dayOfWeek)}"
}
