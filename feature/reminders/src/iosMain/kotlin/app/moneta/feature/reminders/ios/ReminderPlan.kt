package app.moneta.feature.reminders.ios

import app.moneta.core.designsystem.mapping.PlannedLookup
import app.moneta.core.model.common.AppCalendar
import app.moneta.core.model.common.ReminderStore
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.PlannedView
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.recurring.isOneTime
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.feature.reminders.AwaitingReminder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.atTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlin.time.Clock
import kotlin.time.Instant

/** A notification to be shown at [at], in seconds since 1970. */
data class IosReminder(val id: String, val at: Long, val title: String, val body: String)

/**
 * iOS starts nothing at a given hour, so the notifications of the next [DAYS] days are handed to it beforehand, each with what will wait
 * by its day. [awaiting] — what waits now; [promised] — the payments the family has planned and the rules that go on.
 */
data class ReminderPlan(val reminders: List<IosReminder>, val awaiting: Int, val promised: Int, val enabled: Boolean) {
    companion object {
        const val DAYS = 14
    }
}

/** [view] reaches [ReminderPlan.DAYS] days ahead. */
internal fun reminderPlanOf(view: PlannedView, enabled: Boolean, lookup: PlannedLookup, now: Instant): ReminderPlan {
    val days = if (enabled) (0 until ReminderPlan.DAYS).map { view.today.plus(it, DateTimeUnit.DAY) } else emptyList()
    val reminders = days.mapNotNull { day ->
        val at = day.atTime(AwaitingReminder.HOUR, 0).toInstant(AppCalendar.timeZone)
        val awaiting = view.expected.filter { it.date <= day }
        if (at <= now || awaiting.isEmpty()) return@mapNotNull null
        val text = AwaitingReminder.text(awaiting, day, lookup)
        IosReminder("awaiting-$day", at.epochSeconds, "Ждут «Провести»: ${awaiting.size}", (text.lines + listOfNotNull(text.more)).joinToString("\n"))
    }
    val promised = view.rules.count { rule ->
        rule.meta.deletedAt == null && !(rule.isOneTime && OccurrenceKey(rule.id, rule.rule.startDate) in view.handled)
    }
    return ReminderPlan(reminders, view.expected.count { it.date <= view.today }, promised, enabled)
}

class ReminderPlanner(
    private val planner: RecurringPlanner,
    private val store: ReminderStore,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val payees: PayeeRepository,
    private val clock: Clock,
) {
    fun observe(): Flow<ReminderPlan> {
        val lookup = combine(accounts.observeAccounts(includeArchived = true), categories.observeCategories(includeArchived = true), payees.observePayees(), PlannedLookup::of)
        return combine(planner.observe { it.plus(ReminderPlan.DAYS - 1, DateTimeUnit.DAY) }, store.observeEnabled(), lookup) { view, enabled, names ->
            reminderPlanOf(view, enabled, names, clock.now())
        }.distinctUntilChanged()
    }
}
