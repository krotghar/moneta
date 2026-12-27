package app.moneta.core.database.repository

import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.SelectPostedFromRules
import app.moneta.core.database.SelectWithLiveOperation
import app.moneta.core.database.internal.toLocalDate
import app.moneta.core.database.internal.toUuid
import app.moneta.core.model.operation.OperationId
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
    val open = occurrences.filter { it.live_operation_id == null && !it.isSkipped }
    return liveOperations(occurrences, open.mapTo(mutableSetOf()) { it.recurring_operation_id }).mapValues { it.value.first() }
}

/** Every live operation of the occurrences of [ruleIds]: two people may have posted one payment without knowing of each other. */
internal fun MonetaDatabase.livePostings(ruleIds: Set<String>): Map<OccurrenceKey, Set<OperationId>> {
    if (ruleIds.isEmpty()) return emptyMap()
    val occurrences = recurringOccurrenceQueries.selectWithLiveOperation().executeAsList().filter { it.recurring_operation_id in ruleIds }
    val live = liveOperations(occurrences, ruleIds)
    return occurrences.filter { it.id in live }.associate { row ->
        val key = OccurrenceKey(RecurringOperationId(row.recurring_operation_id.toUuid()), row.date.toLocalDate())
        key to live.getValue(row.id).mapTo(mutableSetOf()) { OperationId(it.toUuid()) }
    }
}

/** By the row id of the occurrence, the operation it remembers first; the others are looked for among the rules [searched]. */
private fun MonetaDatabase.liveOperations(occurrences: List<SelectWithLiveOperation>, searched: Set<String>): Map<String, List<String>> {
    val live = mutableMapOf<String, MutableList<String>>()
    occurrences.forEach { row -> row.live_operation_id?.let { live[row.id] = mutableListOf(it) } }
    if (searched.isEmpty()) return live
    val remembered = live.values.flatten().toSet()
    val byRule = occurrences.groupBy { it.recurring_operation_id }
    recurringOccurrenceQueries.selectPostedFromRules(searched).executeAsList().filter { it.id !in remembered }.forEach { operation ->
        val rows = byRule[operation.recurring_operation_id] ?: return@forEach
        live.getOrPut(operation.occurrenceAmong(rows).id) { mutableListOf() } += operation.id
    }
    return live
}

internal val SelectWithLiveOperation.isSkipped: Boolean get() = deleted_at == null && state == OccurrenceState.SKIPPED.name

/** The first posting writes the operation and the occurrence at one moment; a later one leaves only its time and date to go by. */
private fun SelectPostedFromRules.occurrenceAmong(rows: List<SelectWithLiveOperation>): SelectWithLiveOperation =
    rows.filter { it.created_at == created_at }
        .ifEmpty { rows.filter { created_at in it.created_at..it.updated_at } }
        .ifEmpty { rows }
        .minBy { abs(it.date.toLocalDate().toEpochDays() - date.toLocalDate().toEpochDays()) }
