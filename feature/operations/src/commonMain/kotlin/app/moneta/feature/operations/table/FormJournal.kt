package app.moneta.feature.operations.table

import app.moneta.core.designsystem.undo.undoOnlyIf
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.feature.operations.deletion.OperationDeletion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate

/**
 * The repositories for the entry form in the card of the table: they write as the real ones and record how to take each
 * save back. A step gives up if what the form wrote has been changed since. [turns] — shared with the table's own edits.
 */
internal class FormJournal(
    private val realOperations: OperationRepository,
    private val realRecurring: RecurringOperationRepository,
    private val realGoals: SavingsGoalRepository,
    private val turns: UndoTurns,
    private val undoneText: suspend (Operation) -> String?,
    private val onDelete: (OperationId) -> Unit,
    private val onAdded: (Added) -> Unit,
) {
    /** The goal of an operation before a save and after it: the form links the goal once the operation is written. */
    private class GoalChange(val id: OperationId, val before: SavingsGoalId?, var after: SavingsGoalId? = before)

    /** Of the last recorded save. */
    private var goalChange: GoalChange? = null

    val operations: OperationRepository = object : OperationRepository by realOperations {
        override suspend fun create(
            input: OperationInput,
            externalRef: ExternalRef?,
            originalPayee: String?,
            recurringOperationId: RecurringOperationId?,
        ): OperationId = turns.write {
            val id = realOperations.create(input, externalRef, originalPayee, recurringOperationId)
            recordNew(id, input, "Операция добавлена")
            id
        }

        override suspend fun update(id: OperationId, input: OperationInput) = turns.write {
            val goal = read { realGoals.goalOf(id) }
            val before = realOperations.change(setOf(id)) { input }.singleOrNull()
                ?: throw DomainException.NotFound("Operation", id.value.toString())
            recordChange(before, goal)
        }
    }

    val recurring: RecurringOperationRepository = object : RecurringOperationRepository by realRecurring {
        override suspend fun create(input: RecurringOperationInput, externalRef: ExternalRef?): RecurringOperationId = turns.write {
            val id = realRecurring.create(input, externalRef)
            onAdded(Added.Plan(id))
            val written = rule(id) ?: return@write id
            turns.record("Платёж запланирован") {
                undoOnlyIf(rule(id) == written) { CHANGED }
                checkWaiting(id)
                realRecurring.delete(id)
            }
            id
        }

        override suspend fun update(
            id: RecurringOperationId,
            input: RecurringOperationInput,
            putBack: Boolean,
            keepWaiting: List<LocalDate>,
        ) = turns.write {
            val before = rule(id)
            realRecurring.update(id, input, putBack, keepWaiting)
            val written = rule(id)
            if (before == null || written == null || written == before) return@write
            turns.record("Платёж изменён") {
                undoOnlyIf(rule(id) == written) { CHANGED }
                checkWaiting(id)
                realRecurring.update(id, before, putBack = true)
            }
        }

        override suspend fun plan(id: OperationId, input: OperationInput): RecurringOperationId = turns.write {
            val planned = realRecurring.plan(id, input)
            val written = rule(planned) ?: return@write planned
            turns.record("Операция перенесена") {
                undoOnlyIf(rule(planned) == written) { CHANGED }
                checkWaiting(planned)
                // The operation first: if the second write fails, there is one record too many, not one too few.
                realOperations.restore(id)
                realRecurring.delete(planned)
            }
            planned
        }

        override suspend fun post(
            id: RecurringOperationId,
            occurrenceDate: LocalDate,
            operation: OperationInput,
            ruleUpdate: RecurringOperationInput?,
        ): OperationId = turns.write {
            val before = rule(id)
            val posted = realRecurring.post(id, occurrenceDate, operation, ruleUpdate)
            val written = rule(id)
            recordNew(posted, operation, "Проведено") {
                // The amount «for the next ones» goes back too, unless the rule has been changed since.
                if (before != null && written != before && rule(id) == written) realRecurring.update(id, before, putBack = true)
            }
            posted
        }
    }

    val goals: SavingsGoalRepository = object : SavingsGoalRepository by realGoals {
        override suspend fun link(operationId: OperationId, date: LocalDate, goalId: SavingsGoalId?) = turns.write {
            val before = realGoals.goalOf(operationId)
            realGoals.link(operationId, date, goalId)
            val saved = goalChange?.takeIf { it.id == operationId }
            goalChange = null
            when {
                saved != null -> saved.after = goalId
                before != goalId -> turns.record("Цель операции изменена") {
                    undoOnlyIf(realGoals.goalOf(operationId) == goalId) { CHANGED }
                    realGoals.link(operationId, date, before)
                }
            }
        }
    }

    /** «Удалить» of the form is the same deletion as in the table: its step is recorded there. */
    val deletion: OperationDeletion = object : OperationDeletion {
        override val pending: StateFlow<OperationId?> = MutableStateFlow(null)
        override val messages: Flow<String> = emptyFlow()

        override fun delete(id: OperationId) = onDelete(id)

        override fun undo(id: OperationId) = Unit

        override suspend fun takeBack(id: OperationId) = Unit

        override fun settle(id: OperationId) = Unit
    }

    /** Posted or skipped: taking the payment back would bring its money a second time. */
    private suspend fun checkWaiting(id: RecurringOperationId) =
        undoOnlyIf(realRecurring.observeHandled().first().none { it.recurringOperationId == id }) { "Не вернуть: платёж уже проведён или пропущен" }

    private suspend fun rule(id: RecurringOperationId): RecurringOperationInput? =
        read { realRecurring.observeRecurringOperation(id).first()?.toInput() }

    /** What is read for the undo step only must not fail the save: the form would offer to save a second time. */
    private suspend fun <T> read(block: suspend () -> T?): T? = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Throwable) {
        null
    }

    private fun recordNew(id: OperationId, written: OperationInput, text: String, also: suspend () -> Unit = {}) {
        goalChange = GoalChange(id, before = null)
        onAdded(Added.Operation(id))
        turns.record(text) {
            realOperations.deleteUnchanged(id, written)
            also()
        }
    }

    private suspend fun recordChange(before: Operation, goal: SavingsGoalId?) {
        val id = before.id
        val written = read { realOperations.stored(id) } ?: return
        goalChange = null
        if (written.sameAs(before)) return
        val goals = GoalChange(id, goal)
        goalChange = goals
        turns.record("Операция изменена", undoneText(before)) {
            undoOnlyIf(realGoals.goalOf(id) == goals.after) { CHANGED }
            // Before the operation: a goal that is gone would leave it half taken back.
            undoOnlyIf(goal == null || realGoals.observeGoals().first().any { it.id == goal }) { "Не вернуть: цель операции удалена" }
            val undone = realOperations.change(setOf(id), putBack = true) { fresh ->
                undoOnlyIf(fresh.sameAs(written)) { CHANGED }
                before.toInput()
            }
            undoOnlyIf(undone.isNotEmpty()) { "Не вернуть: операции больше нет" }
            if (before.reconciled) realOperations.markReconciled(setOf(id))
            // With the same goal too: the move carries the date of the operation.
            if (goals.after != null || goal != null) realGoals.link(id, before.date, goal)
        }
    }
}

private const val CHANGED = "Не вернуть: запись с тех пор изменили"

internal fun Operation.toInput(): OperationInput = OperationInput(date, details, comment, tagIds)

/** The same to the user: when it was written does not matter. */
internal fun Operation.sameAs(other: Operation): Boolean = toInput() == other.toInput() && reconciled == other.reconciled

internal suspend fun OperationRepository.stored(id: OperationId): Operation? = observeOperation(id).first()

/**
 * Takes back an operation created with [written]. Between the check and the deletion a sync may still change it:
 * milliseconds, and the deletion is a soft one.
 */
internal suspend fun OperationRepository.deleteUnchanged(id: OperationId, written: OperationInput) {
    undoOnlyIf(stored(id)?.let { it.toInput() == written && !it.reconciled } == true) { CHANGED }
    delete(id)
}
