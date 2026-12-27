package app.moneta.sync.client

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToOne
import app.moneta.core.database.MonetaDatabase
import app.moneta.sync.client.engine.SyncEngine
import app.moneta.sync.client.engine.SyncResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Sync while the app runs: at start, every [period], and shortly after local edits. The Android background
 * (WorkManager) is set up by [PlatformSync]; the manual «Синхронизировать» calls [SyncEngine.sync] directly, the
 * toolbar button of the feed — [syncNow]. Both go through the same process lock.
 */
class SyncScheduler(
    private val engine: SyncEngine,
    private val database: MonetaDatabase,
    private val dispatcher: CoroutineDispatcher,
    private val platform: PlatformSync,
    private val periodMillis: Long = 5 * 60_000L,
    private val afterEditMillis: Long = 3_000L,
) {
    /** One cycle right now (the toolbar button): the same engine and lock as the timer, no second path. */
    suspend fun syncNow(): SyncResult = engine.syncOnce()

    /** While someone looks at the app: the family's edits every [pollMillis] instead of every [periodMillis]. */
    suspend fun pollWhile(visible: StateFlow<Boolean>, pollMillis: Long = 60_000L): Nothing {
        while (true) {
            visible.first { it }
            delay(pollMillis)
            if (visible.value) engine.poll()
        }
    }

    /** Suspends while the app is open. */
    @OptIn(FlowPreview::class)
    suspend fun run() = coroutineScope {
        engine.load()
        platform.ensureScheduled()
        launch {
            while (true) {
                engine.sync()
                delay(periodMillis)
            }
        }
        launch {
            database.syncQueries.countUnsyncedChanges().asFlow().mapToOne(dispatcher)
                .drop(1)
                .distinctUntilChanged()
                .filter { it > 0 }
                .debounce(afterEditMillis)
                .collect {
                    try {
                        engine.capture()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // sync() below captures again and reports the problem in the status.
                    }
                    engine.sync()
                }
        }
    }
}

/** Platform part of the background sync: WorkManager on Android, nothing on desktop (the timer runs in the app). */
fun interface PlatformSync {
    fun ensureScheduled()
}
