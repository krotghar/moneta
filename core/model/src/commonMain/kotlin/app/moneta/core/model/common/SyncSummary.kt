package app.moneta.core.model.common

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

data class SyncSummaryLine(val text: String, val icon: String?, val tone: RowTone)

/** One line about the sync state for the settings screen; `null` means "not connected". */
fun interface SyncSummary {
    fun observe(): Flow<SyncSummaryLine?>

    companion object {
        val None = SyncSummary { flowOf(null) }
    }
}
