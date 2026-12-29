package app.moneta.core.model.recurring

import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.datetime.LocalDate

/**
 * A payment kept by a [ScheduleChange] and the rule it came from must not both wait for it after a sync: it is dropped
 * when the rule has it posted or awaits it again, and the rule skips it when the kept one is dealt with. One skipped by
 * the rule alone stays: that is how an undo leaves a kept payment that was changed.
 */
class KeptPayments(
    private val recurring: RecurringOperationRepository,
    private val today: TodaySource,
) {
    /** Until cancelled. */
    suspend fun run() {
        combine(
            today.observeToday(),
            recurring.observeRecurringOperations(),
            recurring.observeHandled(),
            recurring.observePosted(),
        ) { day, rules, handled, posted -> doubles(rules, handled, posted, day) }
            .distinctUntilChanged().conflate().collect { settle(it) }
    }

    private suspend fun settle(doubles: Doubles) {
        doubles.kept.forEach { quietly { recurring.delete(it) } }
        doubles.ofRules.forEach { quietly { recurring.skip(it.recurringOperationId, it.date) } }
    }

    private suspend fun quietly(write: suspend () -> Unit) {
        try {
            write()
        } catch (_: DomainException) {
            // Gone or posted meanwhile.
        }
    }

    /** [kept] — one-time rules to drop, [ofRules] — dates their rules are to skip. */
    data class Doubles(val kept: List<RecurringOperationId>, val ofRules: List<OccurrenceKey>)

    companion object {
        fun doubles(rules: List<RecurringOperation>, handled: Set<OccurrenceKey>, posted: Set<OccurrenceKey>, today: LocalDate): Doubles {
            val live = rules.filter { it.meta.deletedAt == null }.associateBy { it.id }

            fun awaited(key: OccurrenceKey): Boolean {
                val rule = live[key.recurringOperationId] ?: return false
                return RecurringPlan.expected(listOf(rule), handled, maxOf(key.date, today)).any { it.key == key }
            }

            fun twin(key: OccurrenceKey) = OccurrenceKey(ScheduleChange.keptId(key.recurringOperationId, key.date), key.date)

            val kept = live.values.filter { rule ->
                val key = OccurrenceKey(rule.id, rule.rule.startDate)
                rule.isOneTime && key !in handled && twin(key).let { it in posted || awaited(it) }
            }
            return Doubles(kept.map { it.id }, handled.map(::twin).filter { live[it.recurringOperationId]?.isOneTime == false && awaited(it) })
        }
    }
}
