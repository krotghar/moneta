package app.moneta.feature.reminders

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.mapping.PlannedLookup
import app.moneta.core.designsystem.mapping.PlannedOccurrenceUi
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.PlannedView
import app.moneta.core.model.recurring.isOneTime
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Instant

/** The daily notification about operations that wait for «Провести»: [lines] are «название · сумма», [more] the rest. */
data class ReminderText(val title: String, val lines: List<String>, val more: String?)

/** When the daily reminder (7.6) is shown and what it says; pure, the Android worker only draws it. */
object AwaitingReminder {
    const val MAX_LINES = 3
    const val HOUR = 10

    /** From [now] to the next [HOUR]:00 in [zone]; each run schedules the next one, so the time does not drift. */
    fun delayToNext(now: Instant, zone: TimeZone): Duration {
        val date = now.toLocalDateTime(zone).date
        val todayAt = date.atTime(HOUR, 0).toInstant(zone)
        val next = if (todayAt > now) todayAt else date.plus(DatePeriod(days = 1)).atTime(HOUR, 0).toInstant(zone)
        return next - now
    }

    /**
     * What a notification shows on [today]: the day and the awaited occurrences. The same stamp as the last shown one
     * means nothing changed since, and the notification is not repeated that day.
     */
    fun stamp(today: LocalDate, awaiting: List<PlannedOccurrence>): String =
        (listOf(today.toString()) + awaiting.map { "${it.rule.id.value}@${it.date}" }.sorted()).joinToString("|")

    /**
     * The moment to ask for the notification permission: something waits for «Провести», or a one-time rule waits for
     * its date (a future operation was saved) and was not posted ahead of it.
     */
    fun wantsPermission(view: PlannedView): Boolean =
        view.expected.any { it.isDue(view.today) } || view.rules.any { rule ->
            rule.isOneTime && rule.meta.deletedAt == null && rule.rule.startDate > view.today &&
                OccurrenceKey(rule.id, rule.rule.startDate) !in view.handled
        }

    /** Shown only when switched on, when something waits, and not twice a day for the same set. */
    fun shouldNotify(enabled: Boolean, today: LocalDate, awaiting: List<PlannedOccurrence>, lastShown: String?): Boolean =
        enabled && awaiting.isNotEmpty() && stamp(today, awaiting) != lastShown

    /** Occurrences with an unknown account are counted but get no line. */
    fun text(awaiting: List<PlannedOccurrence>, today: LocalDate, lookup: PlannedLookup): ReminderText {
        val lines = awaiting.mapNotNull { occurrence ->
            PlannedOccurrenceUi.row(occurrence, today, lookup)?.let { "${it.title} · ${formatAmount(it.amount, it.amountKind.sign())}" }
        }
        val shown = lines.take(MAX_LINES)
        val rest = awaiting.size - shown.size
        return ReminderText(
            title = "Ждут подтверждения: ${awaiting.size}",
            lines = shown,
            more = if (rest > 0) "и ещё $rest" else null,
        )
    }

    private fun AmountKind.sign(): AmountSign = when (this) {
        AmountKind.Expense, AmountKind.PlannedExpense -> AmountSign.Minus
        AmountKind.Income, AmountKind.PlannedIncome -> AmountSign.Plus
        AmountKind.Transfer -> AmountSign.None
        AmountKind.Balance -> AmountSign.Auto
    }
}
