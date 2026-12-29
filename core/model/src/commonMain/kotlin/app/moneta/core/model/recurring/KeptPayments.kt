package app.moneta.core.model.recurring

import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.datetime.LocalDate

/**
 * Drops a payment kept by a [ScheduleChange] that the rule itself has too: posted or skipped there by a device that did
 * not know of the change yet, or awaited there again. The payment must not wait twice.
 */
class KeptPayments(
    private val recurring: RecurringOperationRepository,
    private val today: TodaySource,
) {
    /** Until cancelled. */
    suspend fun run() {
        combine(today.observeToday(), recurring.observeRecurringOperations(), recurring.observeHandled()) { day, rules, handled ->
            doubled(rules, handled, day)
        }.distinctUntilChanged().conflate().collect { found -> found.forEach { drop(it) } }
    }

    private suspend fun drop(id: RecurringOperationId) {
        try {
            recurring.delete(id)
        } catch (_: DomainException) {
            // Gone meanwhile.
        }
    }

    companion object {
        /** The kept payments nobody has dealt with whose date the rule they came from has dealt with or awaits. */
        fun doubled(rules: List<RecurringOperation>, handled: Set<OccurrenceKey>, today: LocalDate): List<RecurringOperationId> {
            val live = rules.filter { it.meta.deletedAt == null }.associateBy { it.id }
            return live.values.filter { kept ->
                val date = kept.rule.startDate
                val source = OccurrenceKey(ScheduleChange.keptId(kept.id, date), date)
                kept.isOneTime && OccurrenceKey(kept.id, date) !in handled &&
                    (source in handled || live[source.recurringOperationId]?.let { it.awaits(date, handled, today) } == true)
            }.map { it.id }
        }

        private fun RecurringOperation.awaits(date: LocalDate, handled: Set<OccurrenceKey>, today: LocalDate): Boolean =
            RecurringPlan.expected(listOf(this), handled, maxOf(date, today)).any { it.date == date }
    }
}
