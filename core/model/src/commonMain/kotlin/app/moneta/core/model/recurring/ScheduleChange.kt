package app.moneta.core.model.recurring

import app.moneta.core.model.common.PeriodUnit
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.uuid.Uuid

/**
 * Another schedule of a rule counts from tomorrow. The payments that wait by today stay on their dates, each as a rule of
 * its own that happens once ([OneTimePlan]): the rule itself no longer awaits them.
 */
object ScheduleChange {
    /** The dates move. Another ending alone is not a change of the schedule. */
    fun changes(old: RecurrenceRule, new: RecurrenceRule): Boolean =
        old.unit != new.unit || old.step != new.step || old.startDate != new.startDate ||
            new.unit == PeriodUnit.WEEK && old.effectiveWeekdays != new.effectiveWeekdays ||
            new.unit == PeriodUnit.MONTH && old.effectiveMonthDay != new.effectiveMonthDay

    fun trackFrom(old: RecurringOperation, new: RecurrenceRule, today: LocalDate): LocalDate? {
        if (!changes(old.rule, new)) return old.trackFrom
        val tomorrow = today.plus(1, DateTimeUnit.DAY)
        return maxOf(old.trackFrom ?: tomorrow, tomorrow)
    }

    /** The dates of [old] to keep waiting when its schedule becomes [new]. */
    fun waiting(old: RecurringOperation, new: RecurrenceRule, handled: Set<OccurrenceKey>, today: LocalDate): List<LocalDate> =
        if (changes(old.rule, new)) RecurringPlan.expected(listOf(old), handled, today).map { it.date } else emptyList()

    /**
     * The id of the one-time rule that keeps the payment of [rule] on [date]: the same on every device, so that two edits
     * of one rule do not keep it twice. Applied to that id with the same [date] it gives [rule] back.
     */
    fun keptId(rule: RecurringOperationId, date: LocalDate): RecurringOperationId =
        RecurringOperationId(rule.value.toLongs { most, least -> Uuid.fromLongs(most, least xor KEPT_MARK xor date.toEpochDays()) })

    private const val KEPT_MARK = 0x5A5A_0000_0000L
}
