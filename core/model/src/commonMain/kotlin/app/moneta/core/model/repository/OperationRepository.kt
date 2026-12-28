package app.moneta.core.model.repository

import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.coroutines.flow.Flow

/**
 * An operation as [OperationRepository.deleteAll] left it, with the [occurrences] of rules it was a posting of and all the
 * live postings of those occurrences right before the deletion, [postedWith].
 */
data class DeletedOperation(
    val operation: Operation,
    val occurrences: List<OccurrenceKey> = emptyList(),
    val postedWith: Set<OperationId> = emptySet(),
)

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

    /** [update] of every item in a single transaction: a failed one leaves all of them as they were. */
    suspend fun updateAll(items: Map<OperationId, OperationInput>)

    /**
     * Reads every live operation of [ids] and writes what [change] makes of it, all in a single transaction, so nothing
     * gets in between; `null` leaves the operation alone. An exception, from [change] too, leaves all of them as they
     * were. Returns the written operations as they were before. With [putBack] — an undo — a payee deleted since comes back
     * as in [restore].
     */
    suspend fun change(ids: Set<OperationId>, putBack: Boolean = false, change: (Operation) -> OperationInput?): List<Operation>
    suspend fun delete(id: OperationId)

    /**
     * Brings a soft-deleted operation back with the same id, creation time, import key and tags; a live one stays as it
     * is. A payee deleted since comes back with it, or a new live one of the same name takes its place. Throws NotFound for
     * an unknown id and for an account, category or tag deleted since.
     */
    suspend fun restore(id: OperationId)

    /**
     * Soft-deletes the live operations of [ids] that [accept] takes, in a single transaction. Returns them as the
     * deletion left them: what [restoreAll] tells its own deletion by.
     */
    suspend fun deleteAll(ids: Set<OperationId>, accept: (Operation) -> Boolean = { true }): List<DeletedOperation>

    /**
     * Brings back the operations of [deleted] that are still as [deleteAll] left them, in a single transaction: one
     * changed, deleted or restored since (by the family too) is left alone, and so is one whose account, category
     * or tag is gone (the payee is as in [restore]) and one whose occurrence has a live posting that was not there before the deletion: the money
     * would be counted twice.
     * Returns the ids brought back.
     */
    suspend fun restoreAll(deleted: List<DeletedOperation>): Set<OperationId>

    /**
     * Marks live operations as reconciled with a bank statement in a single transaction. Already reconciled and deleted
     * ones are skipped; every changed one gets a new `updatedAt` and a change log entry. [update] clears the mark when the
     * amount, date or account changes.
     */
    suspend fun markReconciled(ids: Set<OperationId>)

    /** Sets or clears the mark of live operations that [accept] allows, in a single transaction; returns the changed ones. */
    suspend fun setReconciled(ids: Set<OperationId>, reconciled: Boolean, accept: (Operation) -> Boolean = { true }): Set<OperationId>

    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findByExternalRef(ref: ExternalRef): Operation?
}
