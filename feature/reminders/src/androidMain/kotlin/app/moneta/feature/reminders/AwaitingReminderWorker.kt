package app.moneta.feature.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.moneta.core.designsystem.mapping.PlannedLookup
import app.moneta.core.model.common.AppCalendar
import app.moneta.core.model.common.ReminderStore
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.navigation.ScreenIntent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.koin.core.context.GlobalContext
import java.util.concurrent.TimeUnit
import kotlin.time.Clock

/** Once a day, around 10:00 of the app calendar: one notification about the operations waiting for «Провести» (7.6). */
class AwaitingReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // A failed run would fail the next one chained after it: the reminder is skipped for the day, the chain goes on.
        runCatching { remind() }.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        enqueue(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    private suspend fun remind() {
        val koin = GlobalContext.get()
        val store = koin.get<ReminderStore>()
        val today = koin.get<TodaySource>().observeToday().first()
        val awaiting = koin.get<RecurringPlanner>().observeAwaiting().first()
        val manager = NotificationManagerCompat.from(applicationContext)
        if (awaiting.isEmpty()) {
            manager.cancel(NOTIFICATION_ID)
            return
        }
        val enabled = store.observeEnabled().first()
        if (!AwaitingReminder.shouldNotify(enabled, today, awaiting, store.lastShown()) || !canNotify()) return
        val lookup = PlannedLookup.of(
            koin.get<AccountRepository>().observeAccounts(includeArchived = true).first(),
            koin.get<CategoryRepository>().observeCategories(includeArchived = true).first(),
            koin.get<PayeeRepository>().observePayees().first(),
        )
        show(applicationContext, AwaitingReminder.text(awaiting, today, lookup))
        store.setLastShown(AwaitingReminder.stamp(today, awaiting))
    }

    private fun canNotify(): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()
    }

    companion object {
        private const val WORK_NAME = "moneta-awaiting-reminder"
        private const val CHANNEL_ID = "planned_operations"
        internal const val NOTIFICATION_ID = 7_6

        private const val SCREEN_FEED = "FEED"

        /** Called on every app start; an already scheduled reminder keeps its time. */
        fun schedule(context: Context) = enqueue(context, ExistingWorkPolicy.KEEP)

        /** One run at the next 10:00, not a periodic one: a periodic run counts its period from when it really ran and drifts. */
        private fun enqueue(context: Context, policy: ExistingWorkPolicy) {
            val delay = AwaitingReminder.delayToNext(Clock.System.now(), AppCalendar.timeZone)
            val request = OneTimeWorkRequestBuilder<AwaitingReminderWorker>()
                .setInitialDelay(delay.inWholeMilliseconds, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, policy, request)
        }

        @Suppress("MissingPermission") // checked by canNotify
        private fun show(context: Context, text: ReminderText) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Запланированные операции", NotificationManager.IMPORTANCE_DEFAULT),
                )
            }
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
            val open = Intent(ScreenIntent.ACTION_OPEN_SCREEN)
                .setComponent(launch.component)
                .putExtra(ScreenIntent.EXTRA_SCREEN, SCREEN_FEED)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val pending = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val style = NotificationCompat.InboxStyle()
            text.lines.forEach(style::addLine)
            text.more?.let(style::setSummaryText)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_planned)
                .setContentTitle(text.title)
                .setContentText(text.lines.firstOrNull())
                .setStyle(style)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build()
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }
}
