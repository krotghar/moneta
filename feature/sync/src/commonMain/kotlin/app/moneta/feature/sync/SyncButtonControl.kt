package app.moneta.feature.sync

import app.moneta.core.model.common.SyncButtonState
import app.moneta.core.model.common.SyncControl
import app.moneta.core.model.common.SyncNowResult
import app.moneta.sync.client.SyncScheduler
import app.moneta.sync.client.engine.SyncEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.datetime.TimeZone
import kotlin.time.Clock

/** The toolbar sync button over the engine status; «sync now» goes through the scheduler, the same lock as the timer. */
internal class SyncButtonControl(
    private val engine: SyncEngine,
    private val scheduler: SyncScheduler,
) : SyncControl {

    override fun observeButton(): Flow<SyncButtonState?> =
        // The ticker keeps «5 мин назад» in the hint from freezing.
        combine(engine.status, minuteTicker()) { status, _ ->
            val now = Clock.System.now()
            val zone = TimeZone.currentSystemDefault()
            toolbarButton(status, now, zone)?.let { button -> button.copy(panelText = panelText(status, now, zone) ?: button.description) }
        }

    override suspend fun syncNow(): SyncNowResult {
        val result = scheduler.syncNow()
        return syncNowResult(result, engine.status.value)
    }

    private fun minuteTicker(): Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(60_000L)
        }
    }
}
