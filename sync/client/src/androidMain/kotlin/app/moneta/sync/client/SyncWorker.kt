package app.moneta.sync.client

import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.moneta.sync.client.engine.SyncEngine
import org.koin.core.context.GlobalContext
import java.util.concurrent.TimeUnit

/**
 * Background sync (S3): every 15 minutes with network, over the engine of the process graph (started by the
 * `Application`, also when the process was started for this worker).
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val engine = GlobalContext.get().get<SyncEngine>()
        engine.load()
        engine.capture()
        val result = engine.syncOnce()
        // A failed cycle may still have applied the pull (the push failed). The widgets' database observer of a process
        // started for this worker may take the pulled data for its first value and skip it.
        if (result.received > 0 || !result.ok) {
            applicationContext.sendBroadcast(Intent(ACTION_DATA_CHANGED).setPackage(applicationContext.packageName))
        }
        return Result.success()
    }

    companion object {
        /** Broadcast inside the package after a background cycle that brought changes. */
        const val ACTION_DATA_CHANGED = "app.moneta.action.DATA_CHANGED"

        private const val WORK_NAME = "moneta-sync"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
