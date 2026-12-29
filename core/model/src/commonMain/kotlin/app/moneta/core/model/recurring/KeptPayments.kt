package app.moneta.core.model.recurring

import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.datetime.LocalDate

/**
 * A payment kept by a [ScheduleChange] and the rule it came from must not both wait for it after a sync, nor lose it
 * between them: the kept one is dropped when the rule has it posted or awaits it again, the rule skips it when the kept
 * one is dealt with, and a dropped one comes back once its posting is deleted. One skipped by the rule alone stays: that
 * is how an undo leaves a kept payment that was changed.
 */
class KeptPayments(
    private val recurring: RecurringOperationRepository,
    private val today: TodaySource,
) {
    /** Until cancelled. */
    suspend fun run() {
        // The flows only say when: together they may show the rules of now with the occurrences of before.
        combine(today.observeToday(), recurring.observeRecurringOperations(), recurring.observeHandled()) { day, _, _ -> day }
            .conflate().collect { recurring.settleKept(it) }
    }

    /** One-time rules to [drop] and to [restore], and the dates their rules are to [skip]. */
    data class Doubles(val drop: List<RecurringOperationId>, val skip: List<OccurrenceKey>, val restore: List<RecurringOperationId>)

    companion object {
        /** [rules] with the deleted ones; [reopened] — occurrences posted once whose operation is deleted. */
        fun doubles(
            rules: List<RecurringOperation>,
            handled: Set<OccurrenceKey>,
            posted: Set<OccurrenceKey>,
            reopened: Set<OccurrenceKey>,
            today: LocalDate,
        ): Doubles {
            val (deleted, alive) = rules.partition { it.meta.deletedAt != null }
            val live = alive.associateBy { it.id }
            val gone = deleted.filter { it.isOneTime }.mapTo(mutableSetOf()) { it.id }

            fun awaited(key: OccurrenceKey): Boolean {
                val rule = live[key.recurringOperationId] ?: return false
                return RecurringPlan.expected(listOf(rule), handled, maxOf(key.date, today)).any { it.key == key }
            }

            fun twin(key: OccurrenceKey) = OccurrenceKey(ScheduleChange.keptId(key.recurringOperationId, key.date), key.date)

            /** The schedule changed after [key]: the rule itself will not await it again. */
            fun left(key: OccurrenceKey): Boolean {
                val rule = live[key.recurringOperationId] ?: return false
                return !rule.isOneTime && rule.trackFrom?.let { it > key.date } == true
            }

            val drop = alive.filter { rule ->
                val key = OccurrenceKey(rule.id, rule.rule.startDate)
                rule.isOneTime && key !in handled && twin(key).let { it in posted || awaited(it) }
            }
            val skip = handled.map(::twin).filter { live[it.recurringOperationId]?.isOneTime == false && awaited(it) }
            val restore = (skip + reopened.filter(::left)).map { twin(it).recurringOperationId }.filter { it in gone }
            return Doubles(drop.map { it.id }, skip, restore.distinct())
        }
    }
}
