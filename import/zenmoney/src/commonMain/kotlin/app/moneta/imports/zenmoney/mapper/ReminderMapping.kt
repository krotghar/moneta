package app.moneta.imports.zenmoney.mapper

import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.imports.zenmoney.dto.ZenReminder
import app.moneta.imports.zenmoney.dto.ZenmoneyDiff
import app.moneta.imports.zenmoney.model.EntityKind
import app.moneta.imports.zenmoney.model.MappedRecurring
import app.moneta.imports.zenmoney.model.PayeeRef
import app.moneta.imports.zenmoney.model.RecurringCandidate
import app.moneta.imports.zenmoney.model.SkipReason
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.time.Instant

private const val DAYS_IN_WEEK = 7
private val PROCESSED_MARKER_STATES = setOf("processed", "deleted")

private fun ZenReminder.isRepeating(): Boolean = interval != null && step > 0

private sealed interface ReminderMapping {
    class Mapped(val rule: RecurrenceRule, val classified: Classification.Mapped) : ReminderMapping
    class Skipped(val reason: SkipReason) : ReminderMapping
}

private fun mapReminder(reminder: ZenReminder, context: MappingContext): ReminderMapping {
    val unit = periodUnitOf(reminder.interval) ?: return ReminderMapping.Skipped(SkipReason.UNSUPPORTED_SHAPE)
    val startDate = runCatching { LocalDate.parse(reminder.startDate) }.getOrNull()
        ?: return ReminderMapping.Skipped(SkipReason.UNSUPPORTED_SHAPE)
    val endDate = reminder.endDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    return when (val classified = classify(reminder.shape(), context)) {
        is Classification.Skipped -> ReminderMapping.Skipped(classified.reason)
        is Classification.Mapped ->
            ReminderMapping.Mapped(ruleOf(reminder, startDate, endDate, unit), classified)
    }
}

/**
 * `points` are offsets inside one interval (`0 <= p < step`, in units of `interval`). Only a day interval of whole
 * weeks with offsets inside the first week is exact: it is a weekly rule on the start weekday plus the offsets.
 * Anything else keeps the rule on the start date.
 */
private fun ruleOf(reminder: ZenReminder, startDate: LocalDate, endDate: LocalDate?, unit: PeriodUnit): RecurrenceRule {
    val points = reminder.points
    val weekly = unit == PeriodUnit.DAY && reminder.step % DAYS_IN_WEEK == 0 &&
        points.any { it != 0 } && points.all { it in 0 until DAYS_IN_WEEK }
    if (!weekly) return RecurrenceRule(startDate, endDate, unit, reminder.step)
    val weekdays = points.map { startDate.plus(it, DateTimeUnit.DAY).dayOfWeek }.toSet()
    return RecurrenceRule(startDate, endDate, PeriodUnit.WEEK, reminder.step / DAYS_IN_WEEK, weekdays)
}

private fun ZenReminder.pointsApplied(rule: RecurrenceRule): Boolean = points.none { it != 0 } || rule.weekdays.isNotEmpty()

/**
 * The day after the latest processed or deleted marker; the effective start of awaiting is never before the rule
 * start. Planned markers are not carried over, a marker earlier than a rule date leaves that date expected.
 */
private fun trackFromMarkers(reminder: ZenReminder, rule: RecurrenceRule, diff: ZenmoneyDiff): LocalDate? =
    diff.reminderMarker
        .filter { it.reminder == reminder.id && it.state?.lowercase() in PROCESSED_MARKER_STATES }
        .mapNotNull { marker -> marker.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } }
        .maxOrNull()
        ?.plus(1, DateTimeUnit.DAY)
        ?.takeIf { it > rule.startDate }

/** Only repeating reminders are offered for selection. `alreadyImported` is filled by the importer side. */
internal fun mapRecurringCandidates(diff: ZenmoneyDiff, context: MappingContext): List<RecurringCandidate> =
    diff.reminder.filter { it.isRepeating() }.mapNotNull { reminder ->
        val mapped = mapReminder(reminder, context) as? ReminderMapping.Mapped ?: return@mapNotNull null
        val classified = mapped.classified
        RecurringCandidate(
            zenId = reminder.id,
            kind = classified.kind,
            amount = classified.amount,
            accountName = context.accountTitles.getValue(classified.primaryAccountZenId),
            categoryName = classified.categoryZenId?.let { context.tagTitles[it] },
            payeeName = payeeNameOf(classified.payee, context),
            unit = mapped.rule.unit,
            step = mapped.rule.step,
            weekdays = mapped.rule.weekdays,
            startDate = mapped.rule.startDate,
            alreadyImported = false,
        )
    }

internal class RecurringMappingResult(
    val recurring: List<MappedRecurring>,
)

internal fun mapRecurring(
    diff: ZenmoneyDiff,
    selectedReminderIds: Set<String>,
    context: MappingContext,
): RecurringMappingResult {
    val result = mutableListOf<MappedRecurring>()
    for (reminder in diff.reminder) {
        if (!reminder.isRepeating()) {
            context.notes.skip(EntityKind.RECURRING, SkipReason.REMINDER_ONE_TIME)
            continue
        }
        if (reminder.id !in selectedReminderIds) {
            context.notes.skip(EntityKind.RECURRING, SkipReason.REMINDER_NOT_SELECTED)
            continue
        }
        when (val mapped = mapReminder(reminder, context)) {
            is ReminderMapping.Skipped -> context.notes.skip(EntityKind.RECURRING, mapped.reason)
            is ReminderMapping.Mapped -> {
                if (!reminder.pointsApplied(mapped.rule)) context.notes.ignoredReminderPoints++
                result += MappedRecurring(
                    zenId = reminder.id,
                    details = mapped.classified.details,
                    comment = reminder.comment,
                    rule = mapped.rule,
                    zenChanged = Instant.fromEpochSeconds(reminder.changed),
                    trackFrom = trackFromMarkers(reminder, mapped.rule, diff),
                )
            }
        }
    }
    return RecurringMappingResult(result)
}
