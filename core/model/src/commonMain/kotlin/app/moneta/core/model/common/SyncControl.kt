package app.moneta.core.model.common

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

enum class SyncButtonKind { Done, Running, Pending, Error, Attention }

/** What the sync button of a toolbar shows: [badge] — the queue counter, [tooltip] — the long-press hint, [description] — for TalkBack. */
data class SyncButtonState(
    val kind: SyncButtonKind,
    val icon: String,
    val badge: String?,
    val tooltip: String,
    val description: String,
    /** The line of the side panel of a wide window: «Сохранено в 22:04». */
    val panelText: String = description,
    /** The last sync ended with a problem, of the network or the server, not cleared yet: stays set while it is retried. */
    val offline: Boolean = false,
)

sealed interface SyncNowResult {
    /** The cycle went through; [received] — records from the family that changed local data. */
    data class Synced(val received: Int) : SyncNowResult

    /** The cycle stopped on a problem; [message] is what to tell the user. */
    data class Failed(val message: String) : SyncNowResult
}

/** The sync button of a toolbar: its state and «sync now». */
interface SyncControl {
    /** `null` means "not in a family": no button. */
    fun observeButton(): Flow<SyncButtonState?>

    suspend fun syncNow(): SyncNowResult

    companion object {
        val None: SyncControl = object : SyncControl {
            override fun observeButton(): Flow<SyncButtonState?> = flowOf(null)
            override suspend fun syncNow(): SyncNowResult = SyncNowResult.Failed("")
        }
    }
}
