package app.moneta.core.model.repository

import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

interface RecurringOperationRepository {
    fun observeRecurringOperations(): Flow<List<RecurringOperation>>
    fun observeRecurringOperation(id: RecurringOperationId): Flow<RecurringOperation?>
    suspend fun create(input: RecurringOperationInput, externalRef: ExternalRef? = null): RecurringOperationId

    /**
     * With [putBack] — an undo — what was deleted since comes back as in [restore]. The payments of [keepWaiting] become
     * one-time rules (`ScheduleChange`) with what the rule says before the update, in the same transaction; a date posted
     * or skipped meanwhile is left out.
     */
    suspend fun update(
        id: RecurringOperationId,
        input: RecurringOperationInput,
        putBack: Boolean = false,
        keepWaiting: List<LocalDate> = emptyList(),
    )
    suspend fun delete(id: RecurringOperationId)

    /**
     * Brings a soft-deleted rule back with the same id, creation time, import key and handled occurrences; a live one
     * stays as it is. Accounts, a category and a payee deleted since come back with it, or a new live payee of the same name.
     *
     * @throws app.moneta.core.model.common.DomainException.NotFound for an unknown id; nothing is written.
     */
    suspend fun restore(id: RecurringOperationId)

    /**
     * Turns the live operation [id] into a one-time rule (`OneTimePlan`) built from [input], in one transaction: the
     * rule gets the id of the operation, the operation is deleted. Two devices of a family that convert the same
     * operation thus write the same record. A rule with that id that already exists is updated (and brought back if
     * deleted).
     *
     * @throws app.moneta.core.model.common.DomainException.NotFound if the operation is not alive; nothing is written.
     * @throws app.moneta.core.model.common.DomainException.Conflict if the operation was posted from a rule; nothing is written.
     */
    suspend fun plan(id: OperationId, input: OperationInput): RecurringOperationId
    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findByExternalRef(ref: ExternalRef): RecurringOperation?

    /**
     * Occurrences that need no action any more: skipped, or posted with an operation that is still alive.
     * Deleting a posted operation makes its occurrence awaited again, restoring it makes it handled again.
     */
    fun observeHandled(): Flow<Set<OccurrenceKey>>

    /** Settles what `KeptPayments` finds by [today], read and written in one transaction. */
    suspend fun settleKept(today: LocalDate)

    /**
     * Posts the occurrence planned for [occurrenceDate] in one transaction: creates [operation] linked to the rule,
     * marks the occurrence posted (reusing its row if it was handled before) and, when [ruleUpdate] is given,
     * updates the rule («new amount for the next ones»). The operation date may differ from [occurrenceDate].
     *
     * @throws app.moneta.core.model.common.DomainException.NotFound if the rule is deleted; nothing is written.
     * @throws app.moneta.core.model.common.DomainException.Conflict if the occurrence is already posted (its
     * operation is live) or skipped; nothing is written.
     */
    suspend fun post(
        id: RecurringOperationId,
        occurrenceDate: LocalDate,
        operation: OperationInput,
        ruleUpdate: RecurringOperationInput? = null,
    ): OperationId

    /**
     * Skips the occurrence planned for [date]: it no longer waits in the feed.
     *
     * @throws app.moneta.core.model.common.DomainException.Conflict if it is already posted (its operation is live).
     */
    suspend fun skip(id: RecurringOperationId, date: LocalDate)

    /** Takes a skip back: the occurrence waits again. Does nothing if the occurrence is not skipped. */
    suspend fun unskip(id: RecurringOperationId, date: LocalDate)
}
