package app.moneta.feature.widgets

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.background
import androidx.glance.LocalSize
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider

internal fun widgetText(size: Int, weight: FontWeight, color: ColorProvider): TextStyle =
    TextStyle(fontSize = size.sp, fontWeight = weight, color = color)

/**
 * Progress of the money against the progress of the month. Glance has no numeric weights, so the fill is set in dp from
 * the real widget size (`SizeMode.Exact`); [horizontalPadding] is the widget padding on one side.
 */
@Composable
internal fun PaceBar(spent: Float, elapsed: Float, over: Boolean, horizontalPadding: Dp) {
    val width = LocalSize.current.width - horizontalPadding * 2
    val colors = GlanceTheme.colors
    Box(modifier = GlanceModifier.fillMaxWidth().height(16.dp), contentAlignment = Alignment.CenterStart) {
        Box(modifier = GlanceModifier.fillMaxWidth().height(8.dp).rounded(colors.surfaceVariant, 4.dp, R.drawable.widget_button_bg)) {}
        Row(modifier = GlanceModifier.fillMaxWidth().height(8.dp)) {
            if (spent > 0f) {
                Box(modifier = GlanceModifier.width(width * spent).height(8.dp).rounded(if (over) WidgetStatusColors.error else WidgetStatusColors.ok, 4.dp, R.drawable.widget_button_bg)) {}
            }
        }
        Row(modifier = GlanceModifier.fillMaxWidth().height(16.dp)) {
            Spacer(modifier = GlanceModifier.width((width * elapsed - 1.dp).coerceAtLeast(0.dp)))
            Box(modifier = GlanceModifier.width(2.dp).height(16.dp).background(colors.onSurface)) {}
        }
    }
}
