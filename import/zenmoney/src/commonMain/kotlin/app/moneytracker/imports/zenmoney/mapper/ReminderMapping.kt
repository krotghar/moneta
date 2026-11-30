package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.recurring.RecurrenceRule
import app.moneytracker.imports.zenmoney.dto.ZenReminder
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.MappedRecurring
import app.moneytracker.imports.zenmoney.model.PayeeRef
import app.moneytracker.imports.zenmoney.model.RecurringCandidate
import app.moneytracker.imports.zenmoney.model.SkipReason
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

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
            ReminderMapping.Mapped(RecurrenceRule(startDate, endDate, unit, reminder.step), classified)
    }
}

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
                if (reminder.points.any { it != 0 }) context.notes.ignoredReminderPoints++
                result += MappedRecurring(
                    zenId = reminder.id,
                    details = mapped.classified.details,
                    comment = reminder.comment,
                    rule = mapped.rule,
                    zenChanged = Instant.fromEpochSeconds(reminder.changed),
                )
            }
        }
    }
    return RecurringMappingResult(result)
}
