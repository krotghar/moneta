package app.moneta.core.model.repository

import app.moneta.core.model.recurring.RecurringPatternKey
import kotlinx.coroutines.flow.Flow

interface HiddenRecurringPatternRepository {
    fun observeHidden(): Flow<Set<RecurringPatternKey>>
    suspend fun hide(key: RecurringPatternKey)
    suspend fun unhide(key: RecurringPatternKey)
}
