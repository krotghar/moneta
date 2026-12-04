package app.moneta.feature.widgets

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Redraws the widgets after a background sync that brought changes and after the date, time or time zone changed. */
class WidgetRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                MonetaWidgets.refreshAll(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}
