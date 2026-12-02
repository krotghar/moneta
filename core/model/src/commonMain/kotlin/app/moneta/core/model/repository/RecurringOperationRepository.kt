package app.moneta.core.model.repository

import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import kotlinx.coroutines.flow.Flow

interface RecurringOperationRepository {
    fun observeRecurringOperations(): Flow<List<RecurringOperation>>
    suspend fun create(input: RecurringOperationInput, externalRef: ExternalRef? = null): RecurringOperationId
    suspend fun update(id: RecurringOperationId, input: RecurringOperationInput)
    suspend fun delete(id: RecurringOperationId)
    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findByExternalRef(ref: ExternalRef): RecurringOperation?
}
