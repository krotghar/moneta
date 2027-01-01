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
import androidx.compose.ui.unit.em
import app.moneta.core.designsystem.icon.MtIcon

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
private const val TONE_WASH = 0.12f

@Composable
fun IosText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    /** In a narrow place at any text size; with a large text a word is never torn. */
    keepsWords: Boolean = false,
) {
    val fit = if (maxLines > 1 && (IosTheme.type.large || keepsWords)) WordFit(style.fontSize) else null
    val shown = if (fit == null) style else style.copy(lineHeight = (style.lineHeight.value / style.fontSize.value).em)
    BasicText(text, modifier, shown.copy(color = color), overflow = TextOverflow.Ellipsis, maxLines = maxLines, autoSize = fit)
}

/** The cell of a grouped list without its content: the margins, the corners and the line to the next row. */
@Composable
fun GroupCell(
    place: RowPlace,
    modifier: Modifier = Modifier,
    separatorInset: Dp = IosMetrics.Margin,
    /** `false` — no line under this cell though the card goes on. */
    separated: Boolean = true,
    content: @Composable () -> Unit,
) {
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
                if (!place.last && separated) {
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

/**
 * The title of a group and its total on the right. [color] — of both, instead of the usual ones; with [expanded] a
 * chevron stands before the title and [onClick] folds the group.
 */
@Composable
fun GroupHeader(
    title: String,
    total: String?,
    spokenTotal: String? = total,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    expanded: Boolean? = null,
    onClick: (() -> Unit)? = null,
) {
    val type = IosTheme.type
    val titleColor = if (color == Color.Unspecified) IosTheme.colors.label else color
    val totalColor = if (color == Color.Unspecified) IosTheme.colors.secondary else color
    val fold = expanded?.let { if (it) "Свернуть" else "Развернуть" }
    val place = modifier
        .fillMaxWidth()
        .then(if (onClick == null) Modifier else Modifier.clickable(interactionSource = null, indication = null, onClick = onClick))
        .padding(start = 32.dp, end = 32.dp, top = 22.dp, bottom = 7.dp)
        .clearAndSetSemantics {
            heading()
            contentDescription = listOfNotNull(title, spokenTotal, fold).joinToString(", ")
            if (onClick != null) {
                role = Role.Button
                onClick(label = fold) { onClick(); true }
            }
        }
    val heading = @Composable { modifier: Modifier ->
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (expanded != null) MtIcon(if (expanded) "expand_less" else "expand_more", size = 18.dp, tint = titleColor)
            IosText(title, type.headline, titleColor)
        }
    }
    if (type.large) {
        Column(place) {
            heading(Modifier)
            if (total != null) FittedText(total, type.subheadline.tabular(), totalColor)
        }
    } else {
        Row(place, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            heading(Modifier.weight(1f))
            if (total != null) IosText(total, type.subheadline.tabular(), totalColor, maxLines = 1)
        }
    }
}

/** A capsule button inside a row or a sheet; [tone] — on a coloured card: its text and a wash of it behind. */
@Composable
fun CapsuleButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
    small: Boolean = false,
    wide: Boolean = false,
    tone: Color = Color.Unspecified,
) {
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
                .background(
                    when {
                        tone != Color.Unspecified -> tone.copy(alpha = TONE_WASH * alpha)
                        else -> (if (prominent) colors.tint else colors.fill).let { it.copy(alpha = it.alpha * alpha) }
                    },
                )
                .heightIn(min = height)
                .widthIn(min = 44.dp)
                .padding(horizontal = if (small) 14.dp else 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            val style = (if (small) IosTheme.type.subheadline else IosTheme.type.body).copy(fontWeight = IosTheme.type.headline.fontWeight)
            val content = when {
                tone != Color.Unspecified -> tone
                prominent -> colors.onTint
                else -> colors.tint
            }
            FittedText(text, style, content.copy(alpha = alpha))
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
        MtIcon(symbol, size = 48.dp, tint = IosTheme.colors.tertiary)
        IosText(text, IosTheme.type.title3.copy(textAlign = TextAlign.Center), IosTheme.colors.label)
    }
}
