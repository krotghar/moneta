package app.moneta.core.database.repository

import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.SelectPostedFromRules
import app.moneta.core.database.SelectWithLiveOperation
import app.moneta.core.database.internal.toLocalDate
import app.moneta.core.database.internal.toUuid
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.OccurrenceState
import app.moneta.core.model.recurring.RecurringOperationId
import kotlin.math.abs

/**
 * The live operation each occurrence is posted with, by the row ids of both. An occurrence remembers only the last
 * operation it was posted with, so one posted earlier and restored since is matched to it here.
 */
fun MonetaDatabase.postedOperations(): Map<String, String> =
    postedOperations(recurringOccurrenceQueries.selectWithLiveOperation().executeAsList())

internal fun MonetaDatabase.postedOperations(occurrences: List<SelectWithLiveOperation>): Map<String, String> {
    val posted = mutableMapOf<String, String>()
    occurrences.forEach { row -> row.live_operation_id?.let { posted[row.id] = it } }
    val open = occurrences.filter { it.id !in posted && !it.isSkipped }
    if (open.isEmpty()) return posted
    val remembered = posted.values.toSet()
    val byRule = occurrences.groupBy { it.recurring_operation_id }
    recurringOccurrenceQueries.selectPostedFromRules(open.mapTo(mutableSetOf()) { it.recurring_operation_id }).executeAsList()
        .filter { it.id !in remembered }
        .forEach { operation ->
            val occurrence = operation.occurrenceAmong(byRule.getValue(operation.recurring_operation_id!!))
            if (occurrence.id !in posted) posted[occurrence.id] = operation.id
        }
    return posted
}

internal fun MonetaDatabase.occurrencesPostedWith(operationId: String): List<OccurrenceKey> {
    val occurrences = recurringOccurrenceQueries.selectWithLiveOperation().executeAsList()
    val posted = postedOperations(occurrences)
    return occurrences.filter { posted[it.id] == operationId }
        .map { OccurrenceKey(RecurringOperationId(it.recurring_operation_id.toUuid()), it.date.toLocalDate()) }
}

internal val SelectWithLiveOperation.isSkipped: Boolean get() = deleted_at == null && state == OccurrenceState.SKIPPED.name

/** The first posting writes the operation and the occurrence at one moment; a later one leaves only its time and date to go by. */
private fun SelectPostedFromRules.occurrenceAmong(rows: List<SelectWithLiveOperation>): SelectWithLiveOperation =
    rows.filter { it.created_at == created_at }
        .ifEmpty { rows.filter { created_at in it.created_at..it.updated_at } }
        .ifEmpty { rows }
        .minBy { abs(it.date.toLocalDate().toEpochDays() - date.toLocalDate().toEpochDays()) }
