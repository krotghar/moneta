package app.moneta.feature.widgets

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.ColorFilter
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.layout.height
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.compose.runtime.Composable

/** From this width «Темп» takes the wide layout; narrower (3×2 and less) is compact, where the labels do not collide. */
internal val PACE_WIDE_MIN_WIDTH = 300.dp

class PaceWidget : GlanceAppWidget() {
    // Exact: the layout gets the real widget size, so the bar and the wide/compact choice follow the real width.
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = paceFor(context, stampOf(context, id))
        provideContent {
            val prefs = currentState<Preferences>()
            val stamp = prefs[REFRESH_STAMP] ?: 0L
            val input by produceState(initial, stamp) { value = paceFor(context, stamp) }
            // Read here, not inside MonetaWidgetTheme: a new stamp must reach the palette even when the data is the same.
            MonetaWidgetTheme(widgetColors(context)) {
                PaceContent(paceWidgetUi(input, prefs[HIDE_AMOUNTS] == true), prefs[HIDE_AMOUNTS] == true, wide = LocalSize.current.width >= PACE_WIDE_MIN_WIDTH)
            }
        }
    }
}

class PaceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PaceWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetDayWorker.schedule(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        cancelDayWorkerIfNoWidgets(context)
    }
}

@Composable
internal fun PaceContent(ui: PaceWidgetUi, hidden: Boolean, wide: Boolean) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val padH = if (wide) 16.dp else 14.dp
    val padV = 14.dp
    val screen = if (ui is PaceWidgetUi.Data) "PACE" else "BUDGET"
    Column(
        modifier = GlanceModifier.fillMaxSize()
            .appWidgetBackground()
            .rounded(colors.widgetBackground, 24.dp, R.drawable.widget_bg)
            .padding(horizontal = padH, vertical = padV)
            .clickable(actionStartActivity(WidgetIntents.openScreen(context, screen))),
    ) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(ui.title, style = widgetText(14, FontWeight.Medium, colors.onSurface), maxLines = 1)
            if (hidden) {
                Spacer(modifier = GlanceModifier.width(4.dp))
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_visibility_off),
                    contentDescription = context.getString(R.string.widget_amounts_hidden),
                    modifier = GlanceModifier.size(14.dp),
                    colorFilter = ColorFilter.tint(colors.onSurfaceVariant),
                )
            }
            if (wide && ui is PaceWidgetUi.Data) {
                Spacer(modifier = GlanceModifier.defaultWeight())
                Text(ui.daysText, style = widgetText(12, FontWeight.Medium, colors.onSurfaceVariant), maxLines = 1)
            }
        }
        when (ui) {
            is PaceWidgetUi.Empty -> Column(modifier = GlanceModifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(
                    if (wide) ui.headline else ui.compactHeadline,
                    style = widgetText(if (wide) 16 else 14, FontWeight.Medium, colors.onSurface),
                )
                Spacer(modifier = GlanceModifier.height(4.dp))
                Text(
                    if (wide) ui.text else ui.compactText,
                    style = widgetText(12, FontWeight.Normal, colors.onSurfaceVariant),
                )
            }
            is PaceWidgetUi.Data -> if (wide) PaceDataWide(ui, padH) else PaceDataCompact(ui, padH)
        }
    }
}

@Composable
private fun ColumnScope.PaceDataWide(ui: PaceWidgetUi.Data, padH: androidx.compose.ui.unit.Dp) {
    val colors = GlanceTheme.colors
    Spacer(modifier = GlanceModifier.height(8.dp))
    Row(modifier = GlanceModifier.fillMaxWidth()) {
        Text(ui.leftLabel, style = widgetText(12, FontWeight.Medium, colors.onSurfaceVariant), maxLines = 1)
        Spacer(modifier = GlanceModifier.width(8.dp))
        Spacer(modifier = GlanceModifier.defaultWeight())
        Text(ui.allocatedText, style = widgetText(12, FontWeight.Medium, colors.onSurfaceVariant), maxLines = 1)
    }
    Text(ui.leftAmount, style = widgetText(24, FontWeight.Bold, if (ui.isOver) WidgetStatusColors.error else colors.onSurface), maxLines = 1)
    Text(ui.perDayText, style = widgetText(12, FontWeight.Normal, colors.onSurfaceVariant), maxLines = 1)
    Spacer(modifier = GlanceModifier.defaultWeight())
    PaceBar(ui.spentFraction, ui.elapsedFraction, ui.isOver, padH)
    Spacer(modifier = GlanceModifier.height(4.dp))
    Text(ui.note, style = widgetText(12, FontWeight.Normal, colors.onSurfaceVariant), maxLines = 1)
}

@Composable
private fun ColumnScope.PaceDataCompact(ui: PaceWidgetUi.Data, padH: androidx.compose.ui.unit.Dp) {
    val colors = GlanceTheme.colors
    Spacer(modifier = GlanceModifier.height(8.dp))
    Text(ui.leftLabel, style = widgetText(12, FontWeight.Medium, colors.onSurfaceVariant), maxLines = 1)
    Text(ui.leftAmount, style = widgetText(20, FontWeight.Bold, if (ui.isOver) WidgetStatusColors.error else colors.onSurface), maxLines = 1)
    Text(ui.perDayShort, style = widgetText(12, FontWeight.Normal, colors.onSurfaceVariant), maxLines = 1)
    Spacer(modifier = GlanceModifier.defaultWeight())
    PaceBar(ui.spentFraction, ui.elapsedFraction, ui.isOver, padH)
    Spacer(modifier = GlanceModifier.height(4.dp))
    Text(ui.elapsedNote, style = widgetText(12, FontWeight.Normal, colors.onSurfaceVariant), maxLines = 1)
}
