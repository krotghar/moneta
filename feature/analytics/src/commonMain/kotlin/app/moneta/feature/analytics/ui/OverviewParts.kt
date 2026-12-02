package app.moneta.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextOverflow
import app.moneta.core.designsystem.component.dashedBorder
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs

/** One legend entry: a solid line, a dashed line, a square swatch or a dashed square. */
internal sealed interface LegendMark {
    data class Line(val color: Color) : LegendMark
    data class DashedLine(val color: Color) : LegendMark
    data class Swatch(val color: Color) : LegendMark
    data class DashedBox(val color: Color) : LegendMark
}

/** Legend under a chart: marks with labels, gap 16; [trailing] (with [trailingIcon]) pushed to the end. */
@Composable
internal fun OverviewLegend(
    items: List<Pair<LegendMark, String>>,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    trailingIcon: String? = null,
) {
    val colors = MonetaTheme.colors
    val style = MonetaTheme.typography.bodySmall
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        items.forEach { (mark, label) ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendMarkBox(mark)
                Text(withCurrencyGlyphs(label), style = style, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }
        if (trailing != null) {
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (trailingIcon != null) MtIcon(trailingIcon, size = 16.dp, tint = colors.onSurfaceVariant)
                Text(trailing, style = style, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun LegendMarkBox(mark: LegendMark) {
    when (mark) {
        is LegendMark.Line -> Box(Modifier.width(14.dp).height(3.dp).clip(MtShapes.full).background(mark.color))
        is LegendMark.DashedLine -> Canvas(Modifier.width(14.dp).height(2.dp)) {
            drawLine(
                mark.color,
                Offset(0f, size.height / 2),
                Offset(size.width, size.height / 2),
                strokeWidth = size.height,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 2.dp.toPx())),
            )
        }
        is LegendMark.Swatch -> Box(Modifier.size(10.dp).clip(MtShapes.xs).background(mark.color))
        is LegendMark.DashedBox -> Box(Modifier.size(10.dp).dashedBorder(1.dp, mark.color, MtShapes.xs, dash = 2.dp, gap = 1.5.dp))
    }
}

/**
 * Section header `mt-dayhead` inside a padded report list: title-small, an optional 18 dp icon and [trailing] at the
 * end. [color] — the title and the icon (overspending); otherwise the icon is `on-surface-variant`.
 */
@Composable
internal fun ReportSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
    trailing: String? = null,
    color: Color = Color.Unspecified,
) {
    val colors = MonetaTheme.colors
    val textColor = if (color != Color.Unspecified) color else colors.onSurface
    Row(modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) MtIcon(icon, size = 18.dp, tint = if (color != Color.Unspecified) color else colors.onSurfaceVariant)
            Text(title, style = MonetaTheme.typography.titleSmall, color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) {
            Text(trailing, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
    }
}

/** `surface-container-low` plate with an icon and a variant text: method notes, «бюджет не начат». */
@Composable
internal fun OverviewInfoNote(text: String, modifier: Modifier = Modifier, icon: String = "info", tint: Color = Color.Unspecified) {
    val colors = MonetaTheme.colors
    val color = if (tint == Color.Unspecified) colors.onSurfaceVariant else tint
    Row(
        modifier.fillMaxWidth().clip(MtShapes.md).background(colors.surfaceContainerLow).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MtIcon(icon, size = 18.dp, tint = color)
        Text(withCurrencyGlyphs(text), style = MonetaTheme.typography.bodySmall, color = color)
    }
}

/** Thin progress strip (6 dp, `primary` on `surface-container-highest`): history months gathered. */
@Composable
internal fun OverviewProgress(fraction: Float, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    Box(modifier.height(6.dp).clip(MtShapes.full).background(colors.surfaceContainerHighest)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(colors.primary))
    }
}

/** A text link in `primary` with a trailing chevron: «Операции конверта ›». */
@Composable
internal fun OverviewTextLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    Row(
        modifier.height(40.dp).clip(MtShapes.full).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text, style = MonetaTheme.typography.labelLarge, color = colors.primary)
        MtIcon("chevron_right", size = 18.dp, tint = colors.primary)
    }
}
