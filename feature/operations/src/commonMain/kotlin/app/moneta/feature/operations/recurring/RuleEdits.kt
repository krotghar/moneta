package app.moneta.feature.operations.recurring

import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.designsystem.undo.UndoRefused
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.recurring.KeptPayments
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.ScheduleChange
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate

private const val GONE = "Не вернуть: правила больше нет"

/** Records how to take back what the card of a wide window writes into a rule. One per app: a step outlives its card. */
internal class RuleEdits(
    private val recurring: RecurringOperationRepository,
    private val history: UndoHistory,
) {
    fun created(id: RecurringOperationId) = history.record("Правило создано") { recurring.delete(id) }

    fun deleted(id: RecurringOperationId) = history.record("Правило удалено") {
        try {
            recurring.restore(id)
        } catch (_: DomainException.NotFound) {
            throw UndoRefused(GONE)
        }
    }

    /** [before] and [after] are the rule as it was stored around the write, [kept] — the payments kept waiting by it. */
    fun changed(before: RecurringOperation, after: RecurringOperation, kept: List<LocalDate> = emptyList()) {
        val old = before.toInput()
        val new = after.toInput()
        if (old == new) return
        history.record("Правило изменено") { takeBack(after.id, old, new, kept) }
    }

    /** Only the groups of fields that still hold what was written: the family's own edit stays. */
    private suspend fun takeBack(id: RecurringOperationId, old: RecurringOperationInput, written: RecurringOperationInput, kept: List<LocalDate>) {
        val current = recurring.observeRecurringOperation(id).first()?.takeIf { it.meta.deletedAt == null }
            ?: throw DomainException.NotFound("RecurringOperation", id.value.toString())
        val now = current.toInput()
        val sameSchedule = now.rule == written.rule && now.trackFrom == written.trackFrom
        val reverted = RecurringOperationInput(
            details = if (now.details == written.details) old.details else now.details,
            comment = if (now.comment == written.comment) old.comment else now.comment,
            rule = if (sameSchedule) old.rule else now.rule,
            trackFrom = if (sameSchedule) old.trackFrom else now.trackFrom,
        )
        // Posted, skipped or changed since: the rule must not await it once more.
        val own = if (sameSchedule) kept.filter { !untouched(id, it, old) } else emptyList()
        val handled = recurring.observeHandled().first()
        own.filter { OccurrenceKey(id, it) !in handled }.forEach { recurring.skip(id, it) }
        if (reverted != now) recurring.update(id, reverted, putBack = true)
        if (sameSchedule) (kept - own.toSet()).forEach { drop(ScheduleChange.keptId(id, it)) }
    }

    private suspend fun untouched(id: RecurringOperationId, date: LocalDate, old: RecurringOperationInput): Boolean {
        val keptId = ScheduleChange.keptId(id, date)
        val kept = recurring.observeRecurringOperation(keptId).first()?.takeIf { it.meta.deletedAt == null } ?: return false
        return kept.toInput() == RecurringOperationInput(old.details, old.comment, OneTimePlan.rule(date)) &&
            OccurrenceKey(keptId, date) !in recurring.observeHandled().first()
    }

    private suspend fun drop(id: RecurringOperationId) {
        try {
            recurring.delete(id)
        } catch (_: DomainException.NotFound) {
            // [KeptPayments] was first.
        }
    }

    private fun RecurringOperation.toInput() = RecurringOperationInput(details, comment, rule, trackFrom)
}
