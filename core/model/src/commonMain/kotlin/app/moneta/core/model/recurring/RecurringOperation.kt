package app.moneta.core.model.recurring

import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.operation.OperationDetails
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.jvm.JvmInline
import kotlin.uuid.Uuid

@JvmInline
value class RecurringOperationId(val value: Uuid)

/**
 * When a rule repeats. «Every N days instead of a calendar month» is `DAY` with `step = N`, there is no separate flag.
 *
 * @property weekdays days of the week of a `WEEK` rule; empty means the weekday of [startDate].
 * @property monthDay day of the month of a `MONTH` rule, 1..31; it is cut to the length of the month, so 31 is
 * «the last day». `null` means the day of [startDate].
 * @property count «N times» ending, counted from [startDate]; excludes [endDate].
 */
data class RecurrenceRule(
    val startDate: LocalDate,
    val endDate: LocalDate?,
    val unit: PeriodUnit,
    val step: Int,
    val weekdays: Set<DayOfWeek> = emptySet(),
    val monthDay: Int? = null,
    val count: Int? = null,
) {
    init {
        if (step <= 0) throw DomainException.InvalidInput("Recurrence step must be positive: $step")
        if (weekdays.isNotEmpty() && unit != PeriodUnit.WEEK) {
            throw DomainException.InvalidInput("Weekdays are only for weekly rules: $unit")
        }
        if (monthDay != null && unit != PeriodUnit.MONTH) {
            throw DomainException.InvalidInput("Month day is only for monthly rules: $unit")
        }
        if (monthDay != null && monthDay !in 1..31) {
            throw DomainException.InvalidInput("Month day must be in 1..31: $monthDay")
        }
        if (count != null && count <= 0) throw DomainException.InvalidInput("Recurrence count must be positive: $count")
        if (count != null && endDate != null) {
            throw DomainException.InvalidInput("Recurrence has both an end date and a count")
        }
        if (endDate != null && endDate < startDate) {
            throw DomainException.InvalidInput("Recurrence ends before it starts: $endDate < $startDate")
        }
    }

    val effectiveWeekdays: Set<DayOfWeek> get() = weekdays.ifEmpty { setOf(startDate.dayOfWeek) }

    val effectiveMonthDay: Int get() = monthDay ?: startDate.day
}

/**
 * @property trackFrom the first day for which occurrences are awaited (service field set by the import and by the
 * form on a schedule change); the effective start of awaiting is `max(startDate, trackFrom)`.
 */
data class RecurringOperationInput(
    val details: OperationDetails,
    val comment: String?,
    val rule: RecurrenceRule,
    val trackFrom: LocalDate? = null,
)

data class RecurringOperation(
    val id: RecurringOperationId,
    val details: OperationDetails,
    val comment: String?,
    val rule: RecurrenceRule,
    val externalRef: ExternalRef?,
    val meta: RecordMeta,
    val trackFrom: LocalDate? = null,
)

fun RecurringOperation.toInput(): RecurringOperationInput = RecurringOperationInput(details, comment, rule, trackFrom)
