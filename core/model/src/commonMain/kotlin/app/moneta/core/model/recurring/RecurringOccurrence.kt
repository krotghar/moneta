package app.moneta.core.model.recurring

import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid

/** How a planned occurrence of a rule was dealt with. */
enum class OccurrenceState { POSTED, SKIPPED }

/** An occurrence is identified by its rule and the planned date, not by the date it was actually posted. */
data class OccurrenceKey(val recurringOperationId: RecurringOperationId, val date: LocalDate)

data class RecurringOccurrence(
    val id: Uuid,
    val key: OccurrenceKey,
    val state: OccurrenceState,
    val operationId: OperationId?,
    val meta: RecordMeta,
) {
    val recurringOperationId: RecurringOperationId get() = key.recurringOperationId
    val date: LocalDate get() = key.date
}

/** An occurrence of a live rule that is awaited: not posted and not skipped. */
data class PlannedOccurrence(val rule: RecurringOperation, val date: LocalDate) {
    val key: OccurrenceKey get() = OccurrenceKey(rule.id, date)

    fun isOverdue(today: LocalDate): Boolean = date < today

    fun isDue(today: LocalDate): Boolean = date <= today
}
