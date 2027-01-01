package app.moneta.core.designsystem.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs

/**
 * The content of a row with money: the sign, the title with what is under it, the amounts. No touch, margins or
 * background. [stacked] — in one column, the amounts under the title and every text wraps.
 */
@Composable
fun MoneyRowContent(
    title: String,
    amount: String,
    stacked: Boolean,
    modifier: Modifier = Modifier,
    avatar: (@Composable () -> Unit)? = null,
    subtitle: (@Composable RowScope.() -> Unit)? = null,
    under: (@Composable () -> Unit)? = null,
    amountColor: Color = MonetaTheme.colors.onSurface,
    second: String? = null,
    secondColor: Color = MonetaTheme.colors.onSurfaceVariant,
    titleColor: Color = MonetaTheme.colors.onSurface,
) {
    val roles = MonetaTheme.roles
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        avatar?.invoke()
        Column(Modifier.weight(1f)) {
            if (stacked) {
                StackedTitle(title, roles.row, titleColor)
                if (subtitle != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { subtitle() }
            } else {
                Text(title, style = roles.row, color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { subtitle() }
                }
            }
            if (under != null) Box(Modifier.padding(top = Spacing.space1)) { under() }
            if (stacked) {
                StackedAmount(amount, roles.amount, amountColor)
                if (second != null) StackedAmount(second, roles.amountSecond, secondColor)
            }
        }
        if (!stacked) {
            Column(horizontalAlignment = Alignment.End) {
                Text(withCurrencyGlyphs(amount), style = roles.amount, color = amountColor, maxLines = 1, softWrap = false)
                if (second != null) {
                    Text(withCurrencyGlyphs(second), style = roles.amountSecond, color = secondColor, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
internal fun StackedTitle(title: String, style: TextStyle, color: Color) {
    val fit = rowLook().stackedFit?.invoke(style.fontSize)
    val shown = if (fit == null) style else style.copy(lineHeight = (style.lineHeight.value / style.fontSize.value).em)
    BasicText(title, style = shown.copy(color = color), autoSize = fit)
}

/** An amount is never cut: it gets smaller. */
@Composable
internal fun StackedAmount(text: String, style: TextStyle, color: Color) {
    BasicText(
        withCurrencyGlyphs(text),
        style = style.copy(color = color),
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
    )
}

/** A line of the subtitle. */
@Composable
internal fun RowSubtitleText(text: String, stacked: Boolean, modifier: Modifier = Modifier) {
    Text(
        withCurrencyGlyphs(text),
        modifier,
        style = MonetaTheme.roles.sub,
        color = MonetaTheme.colors.onSurfaceVariant,
        maxLines = if (stacked) Int.MAX_VALUE else 1,
        overflow = TextOverflow.Ellipsis,
    )
}
