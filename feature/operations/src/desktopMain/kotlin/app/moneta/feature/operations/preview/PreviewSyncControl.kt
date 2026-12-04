package app.moneta.feature.operations.preview

import app.moneta.core.model.common.SyncButtonKind
import app.moneta.core.model.common.SyncButtonState
import app.moneta.core.model.common.SyncControl
import app.moneta.core.model.common.SyncNowResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** Synthetic sync button of the preview: the state is set by the screen, «sync now» spends a second running. */
internal class PreviewSyncControl : SyncControl {
    val state = MutableStateFlow<SyncButtonState?>(DONE)

    /** What the next «sync now» ends with. */
    var fails = false

    override fun observeButton(): Flow<SyncButtonState?> = state

    override suspend fun syncNow(): SyncNowResult {
        val before = state.value
        state.value = RUNNING
        delay(1_000)
        state.value = before
        return if (fails) SyncNowResult.Failed("Нет связи с сервером. Изменения сохранены и уйдут позже") else SyncNowResult.Synced(3)
    }

    companion object {
        val DONE = SyncButtonState(
            SyncButtonKind.Done, "cloud_done", null,
            "Синхронизировано 5 мин назад", "Синхронизировать. Синхронизировано 5 мин назад",
        )
        val RUNNING = SyncButtonState(SyncButtonKind.Running, "sync", null, "Синхронизирую…", "Идёт синхронизация")
        val PENDING = SyncButtonState(
            SyncButtonKind.Pending, "cloud_upload", "2",
            "В очереди 2 изменения · синхронизировано 5 мин назад", "Синхронизировать. В очереди 2 изменения",
        )
        val ERROR = SyncButtonState(
            SyncButtonKind.Error, "cloud_off", null,
            "Нет связи с сервером · последний раз сегодня в 12:05", "Нет связи с сервером. Повторить",
        )
        val ATTENTION = SyncButtonState(
            SyncButtonKind.Attention, "link_off", null,
            "Устройство отключено от семьи", "Устройство отключено от семьи. Открыть синхронизацию",
        )
    }
}
