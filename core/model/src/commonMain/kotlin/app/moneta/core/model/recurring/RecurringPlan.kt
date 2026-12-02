package app.moneta.core.model.recurring

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth

/** Which occurrences of the rules are awaited: pure functions over the rules and the handled occurrences. */
object RecurringPlan {
    /**
     * Occurrences of the live [rules] up to [through] that are neither posted nor skipped, overdue ones included,
     * each as its own item. Ordered by date, then by the creation time of the rule.
     */
    fun expected(
        rules: List<RecurringOperation>,
        handled: Set<OccurrenceKey>,
        through: LocalDate,
    ): List<PlannedOccurrence> = rules
        .filter { it.meta.deletedAt == null }
        .flatMap { rule ->
            val from = effectiveStart(rule)
            if (from > through) {
                emptyList()
            } else {
                rule.rule.dates(from, through)
                    .filter { OccurrenceKey(rule.id, it) !in handled }
                    .map { PlannedOccurrence(rule, it) }
            }
        }
        .sortedWith(compareBy({ it.date }, { it.rule.meta.createdAt }))

    /** The last day of the month that holds `today + 7`: on the 1st of December the feed reaches 31 December. */
    fun feedHorizon(today: LocalDate): LocalDate = today.plus(7, DateTimeUnit.DAY).yearMonth.lastDay

    /**
     * The nearest awaited date of the rule, an overdue one first; `null` when nothing is awaited any more.
     * [today] does not change the answer (overdue dates are simply the earliest ones) and is kept so that callers
     * state the day they ask for.
     */
    @Suppress("UNUSED_PARAMETER")
    fun nextDue(rule: RecurringOperation, handled: Set<OccurrenceKey>, today: LocalDate): LocalDate? {
        val handledOfRule = handled.count { it.recurringOperationId == rule.id }
        return rule.rule.firstDates(effectiveStart(rule), handledOfRule + 1)
            .firstOrNull { OccurrenceKey(rule.id, it) !in handled }
    }

    /** The rule has no dates from [today] on and nothing overdue is waiting. */
    fun isFinished(rule: RecurringOperation, handled: Set<OccurrenceKey>, today: LocalDate): Boolean {
        val last = rule.rule.lastDate() ?: return false
        return last < today && nextDue(rule, handled, today) == null
    }

    private fun effectiveStart(rule: RecurringOperation): LocalDate =
        maxOf(rule.rule.startDate, rule.trackFrom ?: rule.rule.startDate)
}
