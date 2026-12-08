package app.moneta.core.model.recurring

import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.datetime.LocalDate

/**
 * Keeps operations dated after today out of the data (7.6): each one becomes a one-time rule ([OneTimePlan]) that
 * waits for «Провести» once its date comes. Catches what the entry screen does not create itself: operations imported,
 * entered before 7.6, restored from a backup or synced from an older app of the family. Operations whose date has
 * already come are left alone, as are those posted from a rule.
 */
class FutureOperationConverter(
    private val operations: OperationRepository,
    private val recurring: RecurringOperationRepository,
    private val today: TodaySource,
) {
    /** Converts until cancelled: on start, whenever the operations change and when the day changes. */
    suspend fun run() {
        combine(today.observeToday(), operations.observeOperations()) { day, list -> candidates(list, day) }
            .distinctUntilChanged()
            .conflate()
            .collect { found -> found.forEach { convert(it) } }
    }

    private suspend fun convert(operation: Operation) {
        try {
            recurring.plan(operation.id, OperationInput(operation.date, operation.details, operation.comment, operation.tagIds))
        } catch (_: DomainException) {
            // Deleted meanwhile, or its account or category is gone: nothing to convert, the next change retries.
        }
    }

    companion object {
        /** Live operations dated after [today] that were not posted from a rule. */
        fun candidates(operations: List<Operation>, today: LocalDate): List<Operation> =
            operations.filter { it.meta.deletedAt == null && it.date > today && it.recurringOperationId == null }
    }
}
