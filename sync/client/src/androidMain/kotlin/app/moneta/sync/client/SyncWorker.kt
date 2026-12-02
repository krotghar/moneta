package app.moneta.sync.client

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.moneta.core.database.AndroidDatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.sync.client.api.KtorSyncApi
import app.moneta.sync.client.engine.SyncEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import org.koin.core.context.GlobalContext
import java.util.concurrent.TimeUnit
import kotlin.time.Clock

/**
 * Background sync (S3): every 15 minutes with network. While the app is open its Koin graph (started by the UI) is
 * used; otherwise the worker opens the database on its own for one cycle.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val shared = GlobalContext.getOrNull()?.getOrNull<SyncEngine>()
        if (shared != null) {
            shared.sync()
            return Result.success()
        }
        val platform = AndroidDatabasePlatform(applicationContext)
        val driver = platform.createDriver()
        val http = HttpClient(OkHttp)
        return try {
            val engine = SyncEngine(
                MonetaDatabase(driver), driver, KtorSyncApi(http), AndroidSyncTokenStore(applicationContext),
                Clock.System, platform.dispatcher,
            )
            engine.load()
            engine.capture()
            engine.sync()
            Result.success()
        } finally {
            http.close()
            driver.close()
        }
    }

    companion object {
        private const val WORK_NAME = "moneta-sync"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
