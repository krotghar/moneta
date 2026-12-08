package app.moneta.core.model.recurring

import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate

/** A snapshot of what is awaited: the feed, the account card and the budget read it. */
data class PlannedView(
    val today: LocalDate,
    val rules: List<RecurringOperation>,
    val handled: Set<OccurrenceKey>,
    val expected: List<PlannedOccurrence>,
)

class RecurringPlanner(
    private val repository: RecurringOperationRepository,
    private val today: TodaySource,
) {
    /** Re-emits when the day changes, a rule changes or an occurrence is posted or skipped. */
    fun observe(through: (today: LocalDate) -> LocalDate): Flow<PlannedView> = combine(
        today.observeToday(),
        repository.observeRecurringOperations(),
        repository.observeHandled(),
    ) { day, rules, handled ->
        PlannedView(day, rules, handled, RecurringPlan.expected(rules, handled, through(day)))
    }

    fun observeFeed(): Flow<PlannedView> = observe(RecurringPlan::feedHorizon)

    /** Occurrences dated today or earlier that are neither posted nor skipped: they wait for «Провести». */
    fun observeAwaiting(): Flow<List<PlannedOccurrence>> = observe { it }.map { it.expected }.distinctUntilChanged()
}
