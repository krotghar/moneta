package app.moneta.feature.widgets

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.ColorFilter
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.unit.ColorProvider
import app.moneta.core.budget.BudgetHealth
import kotlinx.datetime.LocalDate

class FreeWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = freeFor(context, stampOf(context, id))
        provideContent {
            val prefs = currentState<Preferences>()
            val stamp = prefs[REFRESH_STAMP] ?: 0L
            val data by produceState(initial, stamp) { value = freeFor(context, stamp) }
            // Read here, not inside MonetaWidgetTheme: a new stamp must reach the palette even when the data is the same.
            MonetaWidgetTheme(widgetColors(context)) {
                val hidden = prefs[HIDE_AMOUNTS] == true
                FreeContent(freeWidgetUi(data.first, data.second, hidden), hidden)
            }
        }
    }
}

class FreeWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = FreeWidget()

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
internal fun FreeContent(ui: FreeWidgetUi, hidden: Boolean) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val background: ColorProvider
    val text: ColorProvider
    val amount: ColorProvider
    when (ui.tone) {
        FreeTone.POSITIVE -> {
            background = WidgetStatusColors.okContainer
            text = WidgetStatusColors.onOkContainer
            amount = WidgetStatusColors.onOkContainer
        }
        FreeTone.NEGATIVE -> {
            background = WidgetStatusColors.errorContainer
            text = WidgetStatusColors.onErrorContainer
            amount = WidgetStatusColors.error
        }
        FreeTone.ZERO, FreeTone.NOT_STARTED -> {
            background = colors.widgetBackground
            text = colors.onSurface
            amount = colors.onSurface
        }
    }
    Column(
        modifier = GlanceModifier.fillMaxSize()
            .appWidgetBackground()
            .rounded(background, 24.dp, R.drawable.widget_bg)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .clickable(actionStartActivity(WidgetIntents.openScreen(context, "BUDGET"))),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(ui.title, style = widgetText(12, FontWeight.Medium, text), maxLines = 1)
            if (hidden) {
                Spacer(modifier = GlanceModifier.width(4.dp))
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_visibility_off),
                    contentDescription = context.getString(R.string.widget_amounts_hidden),
                    modifier = GlanceModifier.size(14.dp),
                    colorFilter = ColorFilter.tint(text),
                )
            }
        }
        Text(ui.amount, style = widgetText(24, FontWeight.Bold, amount), maxLines = 1)
        Text(ui.note, style = widgetText(12, FontWeight.Normal, text), maxLines = 1)
    }
}
