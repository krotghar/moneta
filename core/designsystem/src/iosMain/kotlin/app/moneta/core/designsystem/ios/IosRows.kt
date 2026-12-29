package app.moneta.core.designsystem.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The place of a row in its group: the corners of an `insetGrouped` list. */
@Immutable
data class RowPlace(val first: Boolean, val last: Boolean) {
    companion object {
        val Single = RowPlace(first = true, last = true)

        fun of(index: Int, size: Int) = RowPlace(index == 0, index == size - 1)
    }
}

object IosMetrics {
    val Margin = 16.dp
    val Corner = 26.dp
    val RowHeight = 52.dp
    val Avatar = 32.dp

    /** The text of a row with a sign starts here from the edge of the row; at the accessibility sizes rows have no sign. */
    val TextInset: Dp @Composable @ReadOnlyComposable get() = if (IosTheme.type.huge) Margin else 60.dp
}

private val hairline = 0.5.dp

@Composable
fun IosText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    /** In a narrow place at any text size; with a large text a word is never torn. */
    keepsWords: Boolean = false,
    /** An amount: it is made smaller, never cut. */
    whole: Boolean = false,
) {
    val fit = if (whole) TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = style.fontSize, stepSize = 1.sp) else if (maxLines > 1 && (IosTheme.type.large || keepsWords)) WordFit(style.fontSize) else null
    BasicText(text, modifier, style.copy(color = color), overflow = TextOverflow.Ellipsis, maxLines = maxLines, autoSize = fit)
}

/** The cell of a grouped list without its content: the margins, the corners and the line to the next row. */
@Composable
fun GroupCell(place: RowPlace, modifier: Modifier = Modifier, separatorInset: Dp = IosMetrics.Margin, content: @Composable () -> Unit) {
    val top = if (place.first) IosMetrics.Corner else 0.dp
    val bottom = if (place.last) IosMetrics.Corner else 0.dp
    val separator = IosTheme.colors.separator
    Box(
        modifier
            .padding(horizontal = IosMetrics.Margin)
            .fillMaxWidth()
            .clip(RoundedCornerShape(top, top, bottom, bottom))
            .background(IosTheme.colors.cell)
            .drawWithContent {
                drawContent()
                if (!place.last) {
                    val y = size.height - hairline.toPx() / 2
                    drawLine(separator, Offset(separatorInset.toPx(), y), Offset(size.width - IosMetrics.Margin.toPx(), y), hairline.toPx())
                }
            },
    ) { content() }
}

/** What VoiceOver says and does with a row as a whole: one phrase, and the swipes as actions. */
fun Modifier.spokenRow(text: String, actions: List<RowAction> = emptyList(), onClick: (() -> Unit)?): Modifier = clearAndSetSemantics {
    contentDescription = text
    if (onClick != null) {
        role = Role.Button
        onClick { onClick(); true }
    }
    customActions = actions.map { CustomAccessibilityAction(it.title) { it.run(); true } }
}

/** A row that darkens at once under the finger, without a ripple. */
@Composable
fun PressableRow(onClick: (() -> Unit)?, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val press = if (onClick == null) Modifier else Modifier.clickable(touches, indication = null, onClick = onClick)
    Row(
        modifier
            .fillMaxWidth()
            .then(press)
            .background(if (pressed) IosTheme.colors.pressed else IosTheme.colors.cell)
            .heightIn(min = IosMetrics.RowHeight)
            .padding(horizontal = IosMetrics.Margin, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** A title with its value on the right; with a large text the value goes under the title. */
@Composable
fun ValueRow(title: String, value: String, symbol: String = "chevron.right", onClick: (() -> Unit)?) {
    val colors = IosTheme.colors
    val type = IosTheme.type
    PressableRow(onClick, Modifier.spokenRow(listOf(title, value).filter { it.isNotEmpty() }.joinToString(", "), onClick = onClick)) {
        if (type.large) {
            Column(Modifier.weight(1f)) {
                IosText(title, type.body, colors.label)
                if (value.isNotEmpty()) IosText(value, type.subheadline, colors.secondary)
            }
        } else {
            IosText(title, type.body, colors.label)
            IosText(value, type.body.copy(textAlign = TextAlign.End), colors.secondary, Modifier.weight(1f), maxLines = 1)
        }
        SfSymbol(symbol, 13f, colors.tertiary, bold = true)
    }
}

/** The title of a group and its total on the right. */
@Composable
fun GroupHeader(title: String, total: String?, spokenTotal: String? = total, modifier: Modifier = Modifier) {
    val type = IosTheme.type
    val place = modifier
        .fillMaxWidth()
        .padding(start = 32.dp, end = 32.dp, top = 22.dp, bottom = 7.dp)
        .clearAndSetSemantics {
            heading()
            contentDescription = listOfNotNull(title, spokenTotal).joinToString(", ")
        }
    val sum = @Composable { if (total != null) IosText(total, type.subheadline.tabular(), IosTheme.colors.secondary, maxLines = 1, whole = type.large) }
    if (type.huge) {
        Column(place) {
            IosText(title, type.headline, IosTheme.colors.label)
            sum()
        }
    } else {
        Row(place, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            IosText(title, type.headline, IosTheme.colors.label, Modifier.weight(1f))
            sum()
        }
    }
}

/** A capsule button inside a row or a sheet. */
@Composable
fun CapsuleButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, prominent: Boolean = false, small: Boolean = false, wide: Boolean = false) {
    val colors = IosTheme.colors
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val alpha = if (pressed) 0.6f else 1f
    val height = if (small && !IosTheme.type.large) 34.dp else if (small) 44.dp else 50.dp
    // The touch area is 44 whatever the button looks like.
    Box(modifier.clickable(touches, indication = null, role = Role.Button, onClick = onClick).defaultMinSize(minHeight = 44.dp), contentAlignment = Alignment.Center) {
        Box(
            (if (wide) Modifier.fillMaxWidth() else Modifier)
                .clip(RoundedCornerShape(percent = 50))
                .background((if (prominent) colors.tint else colors.fill).let { it.copy(alpha = it.alpha * alpha) })
                .heightIn(min = height)
                .widthIn(min = 44.dp)
                .padding(horizontal = if (small) 14.dp else 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            val style = (if (small) IosTheme.type.subheadline else IosTheme.type.body).copy(fontWeight = IosTheme.type.headline.fontWeight)
            IosText(text, style.copy(textAlign = TextAlign.Center), (if (prominent) colors.onTint else colors.tint).copy(alpha = alpha), maxLines = if (IosTheme.type.large) 2 else 1)
        }
    }
}

/** Nothing to show: a symbol and one phrase. */
@Composable
fun EmptyNote(symbol: String, text: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().heightIn(min = 380.dp).padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SfSymbol(symbol, 36f, IosTheme.colors.tertiary)
        IosText(text, IosTheme.type.title3.copy(textAlign = TextAlign.Center), IosTheme.colors.label)
    }
}
