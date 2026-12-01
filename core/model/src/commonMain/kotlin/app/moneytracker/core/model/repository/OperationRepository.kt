package app.moneytracker.core.model.repository

import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.operation.NewOperation
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationFilter
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.recurring.RecurringOperationId
import kotlinx.coroutines.flow.Flow

interface OperationRepository {
    /** Ordered by date DESC, createdAt DESC. */
    fun observeOperations(filter: OperationFilter = OperationFilter()): Flow<List<Operation>>
    fun observeOperation(id: OperationId): Flow<Operation?>
    suspend fun create(
        input: OperationInput,
        externalRef: ExternalRef? = null,
        originalPayee: String? = null,
        recurringOperationId: RecurringOperationId? = null,
    ): OperationId

    /** Single transaction. */
    suspend fun createAll(items: List<NewOperation>): List<OperationId>
    suspend fun update(id: OperationId, input: OperationInput)
    suspend fun delete(id: OperationId)

    /**
     * Brings a soft-deleted operation back with the same id, creation time, import key and tags; a live one stays as it
     * is. Throws NotFound for an unknown id and for an account, category, payee or tag deleted since.
     */
    suspend fun restore(id: OperationId)
    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findByExternalRef(ref: ExternalRef): Operation?
}
