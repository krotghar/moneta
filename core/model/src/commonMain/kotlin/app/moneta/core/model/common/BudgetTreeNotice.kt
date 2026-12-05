package app.moneta.core.model.common

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** The one-time notice of 6.9 about the recalculated history; kept on this device only, not synced. */
interface BudgetTreeNotice {
    fun observeSeen(): Flow<Boolean>

    suspend fun markSeen()

    /** Nothing to show: the notice counts as seen. */
    object None : BudgetTreeNotice {
        override fun observeSeen(): Flow<Boolean> = flowOf(true)

        override suspend fun markSeen() = Unit
    }
}
