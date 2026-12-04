package app.moneta.feature.widgets

import android.content.BroadcastReceiver
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.moneta.core.model.common.AppCalendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** Redraws the widgets once a day, just after midnight of the app calendar. */
class WidgetDayWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        MonetaWidgets.refreshAll(applicationContext)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "moneta-widgets-day"

        fun schedule(context: Context) {
            val zone = AppCalendar.timeZone.id.let(java.time.ZoneId::of)
            val now = ZonedDateTime.now(zone)
            var next = now.toLocalDate().atTime(0, 1).atZone(zone)
            if (!next.isAfter(now)) next = next.plusDays(1)
            val request = PeriodicWorkRequestBuilder<WidgetDayWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(Duration.between(now, next))
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}

/** Called from `onDisabled` of a widget receiver: the daily work stops with the last placed widget. */
internal fun BroadcastReceiver.cancelDayWorkerIfNoWidgets(context: Context) {
    val pending = goAsync()
    CoroutineScope(Dispatchers.Default).launch {
        try {
            if (!MonetaWidgets.hasAny(context)) WidgetDayWorker.cancel(context)
        } finally {
            pending.finish()
        }
    }
}
