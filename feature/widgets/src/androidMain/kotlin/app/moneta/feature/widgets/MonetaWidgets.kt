package app.moneta.feature.widgets

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState

object MonetaWidgets {
    /** Redraws the placed «Темп», «Свободно» and «Счёт» widgets: a new refresh stamp makes them reread the data. */
    suspend fun refreshAll(context: Context) {
        val manager = GlanceAppWidgetManager(context)
        // One stamp for all instances: they share one calculation.
        val stamp = System.currentTimeMillis()
        listOf<GlanceAppWidget>(PaceWidget(), FreeWidget(), AccountWidget()).forEach { widget ->
            manager.getGlanceIds(widget.javaClass).forEach { id ->
                updateAppWidgetState(context, id) { it[REFRESH_STAMP] = stamp }
                widget.update(context, id)
            }
        }
    }

    suspend fun hasAny(context: Context): Boolean {
        val manager = GlanceAppWidgetManager(context)
        return listOf(PaceWidget::class.java, FreeWidget::class.java, AccountWidget::class.java)
            .any { manager.getGlanceIds(it).isNotEmpty() }
    }
}
