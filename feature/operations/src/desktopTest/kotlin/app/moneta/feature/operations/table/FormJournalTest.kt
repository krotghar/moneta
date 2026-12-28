package app.moneta.feature.operations.table

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.feature.operations.table.logic.FieldEdit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val REFUSED = "Не вернуть: запись с тех пор изменили"
private const val HANDLED = "Не вернуть: платёж уже проведён или пропущен"

class FormJournalTest {
    private val stand = TableStand()
    private val journal = stand.koin.get<OperationEdits>().forms
    private val rules = stand.koin.get<RecurringOperationRepository>()
    private val goals = stand.koin.get<SavingsGoalRepository>()

    @AfterTest
    fun tearDown() = stand.close()

    private class Seed(val card: AccountId, val id: OperationId, val before: Operation)

    private fun seed(reconciled: Boolean = false): Seed = stand.run {
        val card = stand.account("Карта")
        val id = stand.add(december(20), OperationDetails.Expense(card, 100, null, null), "before")
        if (reconciled) stand.operations.markReconciled(setOf(id))
        Seed(card, id, checkNotNull(stand.operations.stored(id)))
    }

    private fun undo() = stand.run { stand.undo.undoLast() }

    private fun Operation?.like(other: Operation): Operation? = this?.copy(meta = other.meta)

    private fun rule(id: RecurringOperationId): RecurringOperationInput? = stand.run { rules.observeRecurringOperation(id).first()?.toInput() }

    @Test
    fun `WHEN a reconciled operation is saved with another amount and undone EXPECT the version before and its mark`() {
        // Prepare
        val seed = seed(reconciled = true)
        val expected = seed.before

        // Do
        stand.run { journal.operations.update(seed.id, OperationInput(december(18), OperationDetails.Expense(seed.card, 900, null, null), "after", emptySet())) }
        undo()
        val actual = stand.stored(seed.id).like(seed.before)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payee before the save was merged since EXPECT undo to bring it back in an operation and a rule`() {
        // Prepare
        val card = seed().card
        val payees = stand.koin.get<PayeeRepository>()
        val (old, other) = stand.run { stand.payee("Shop") to stand.payee("Other") }
        fun input(payee: PayeeId) = OperationInput(december(20), OperationDetails.Expense(card, 100, null, payee), null, emptySet())
        val id = stand.run { stand.operations.create(input(old)) }
        val rule = stand.run { rules.create(OneTimePlan.input(input(old).copy(date = december(30)))) }
        val expected = old to old

        // Do
        stand.run {
            journal.operations.update(id, input(other))
            journal.recurring.update(rule, OneTimePlan.input(input(other).copy(date = december(30))))
            payees.merge(old, other)
        }
        undo()
        val inRule = (rule(rule)?.details as OperationDetails.Expense).payeeId
        // Merged again, or the rule would keep the payee alive for the operation.
        stand.run { payees.merge(old, other) }
        undo()
        val actual = (stand.stored(id)?.details as OperationDetails.Expense).payeeId to inRule

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a merged payee is saved EXPECT it refused and, before a posting, brought back in the rule by undo`() {
        // Prepare
        val seed = seed()
        val payees = stand.koin.get<PayeeRepository>()
        val (old, other) = stand.run { stand.payee("Shop") to stand.payee("Other") }
        fun rent(payee: PayeeId, minor: Long) = OperationDetails.Expense(seed.card, minor, null, payee)
        val plan = RecurringOperationInput(rent(old, 700), null, RecurrenceRule(december(5), null, PeriodUnit.MONTH, 1, monthDay = 5))
        val rule = stand.run { rules.create(plan) }
        stand.run {
            val update = plan.copy(details = rent(other, 900))
            journal.recurring.post(rule, december(5), OperationInput(december(5), rent(other, 900), null, emptySet()), update)
            payees.merge(old, other)
        }
        val expected = true to rent(old, 700)

        // Do
        val refused = stand.run {
            runCatching { journal.operations.update(seed.id, seed.before.toInput().copy(details = rent(old, 100))) }.exceptionOrNull() is DomainException.PayeeGone
        }
        undo()
        val actual = refused to rule(rule)?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN family changes the operation after the save EXPECT undo refused`() {
        // Prepare
        val seed = seed()
        stand.run {
            journal.operations.update(seed.id, seed.before.toInput().copy(comment = "after"))
            stand.operations.update(seed.id, seed.before.toInput().copy(comment = "theirs"))
        }
        val expected = "theirs" to REFUSED

        // Do
        undo()
        val actual = stand.stored(seed.id)?.comment to stand.undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is changed in the form EXPECT no step`() {
        // Prepare
        val seed = seed()
        val expected = null

        // Do
        stand.run { journal.operations.update(seed.id, seed.before.toInput()) }
        val actual = stand.undo.notice.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new operation is undone and when it was changed since EXPECT it deleted and kept`() {
        // Prepare
        val seed = seed()
        val expected = listOf(null, "theirs")

        // Do
        val actual = listOf(false, true).map { changed ->
            val id = stand.run { journal.operations.create(seed.before.toInput()) }
            if (changed) stand.run { stand.operations.update(id, seed.before.toInput().copy(comment = "theirs")) }
            undo()
            stand.stored(id)?.comment
        }

        // Check
        assertEquals(expected, actual)
    }

    private class GoalSeed(val seed: Seed, val id: OperationId, val first: SavingsGoalId, val second: SavingsGoalId)

    private fun goalSeed(): GoalSeed {
        val seed = seed()
        return stand.run {
            val deposit = stand.account("Вклад", inBudget = false)
            val first = goals.create(deposit, SavingsGoalInput("Ремонт", 1_000, null))
            val second = goals.create(deposit, SavingsGoalInput("Отпуск", 1_000, null))
            val id = stand.add(december(10), OperationDetails.Transfer(seed.card, 100, deposit, 100, null))
            goals.link(id, december(10), first)
            GoalSeed(seed, id, first, second)
        }
    }

    @Test
    fun `WHEN the date and the goal are saved and undone EXPECT both back in one step`() {
        // Prepare
        val seed = goalSeed()
        val before = checkNotNull(stand.stored(seed.id))
        val expected = Triple(before, seed.first, december(10))

        // Do
        stand.run {
            journal.operations.update(seed.id, before.toInput().copy(date = december(12)))
            journal.goals.link(seed.id, december(12), seed.second)
        }
        undo()
        val actual = stand.run {
            Triple(stand.operations.stored(seed.id).like(before), goals.goalOf(seed.id), goals.observeMoves().first().single().date)
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the goal is changed EXPECT a step of its own`() {
        // Prepare
        val seed = goalSeed()
        val before = checkNotNull(stand.stored(seed.id))
        val expected = seed.second to seed.first

        // Do
        stand.run {
            journal.operations.update(seed.id, before.toInput())
            journal.goals.link(seed.id, december(10), seed.second)
        }
        val saved = stand.run { goals.goalOf(seed.id) }
        undo()
        val actual = saved to stand.run { goals.goalOf(seed.id) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a payment is posted with a new amount for the next ones and undone EXPECT it waiting and the rule as before`() {
        // Prepare
        val seed = seed()
        val input = RecurringOperationInput(
            OperationDetails.Expense(seed.card, 500, null, null), "rent", RecurrenceRule(december(5), null, PeriodUnit.MONTH, 1),
        )
        val id = stand.run { rules.create(input) }
        val before = rule(id)
        val expected = Triple(1, 0, before)

        // Do
        stand.run {
            journal.recurring.post(
                id, december(5), OperationInput(december(26), OperationDetails.Expense(seed.card, 700, null, null), "rent", emptySet()),
                input.copy(details = OperationDetails.Expense(seed.card, 700, null, null)),
            )
        }
        val handled = stand.run { rules.observeHandled().first().size }
        undo()
        val actual = Triple(handled, stand.run { rules.observeHandled().first().size }, rule(id))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is moved to the future and undone EXPECT the operation back and no payment`() {
        // Prepare
        val seed = seed()
        val expected = seed.before to null

        // Do
        val planned = stand.run { journal.recurring.plan(seed.id, seed.before.toInput().copy(date = december(30))) }
        undo()
        val actual = stand.stored(seed.id).like(seed.before) to rule(planned)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a future payment is added, moved and both are undone EXPECT each step taken back`() {
        // Prepare
        val seed = seed()
        val first = OneTimePlan.input(seed.before.toInput().copy(date = december(28)))
        val second = OneTimePlan.input(seed.before.toInput().copy(date = december(30)))
        val expected = listOf(december(30), december(28), null)

        // Do
        val id = stand.run { journal.recurring.create(first) }
        stand.run { journal.recurring.update(id, second) }
        val actual = List(3) { step ->
            if (step > 0) undo()
            rule(id)?.rule?.startDate
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation moved to the future is posted and the move is undone EXPECT undo refused and one operation`() {
        // Prepare
        val seed = seed()
        val planned = stand.run { journal.recurring.plan(seed.id, seed.before.toInput().copy(date = december(30))) }
        val posted = stand.run { rules.post(planned, december(30), seed.before.toInput()) }
        val expected = listOf(posted) to HANDLED

        // Do
        undo()
        val actual = stand.all().map { it.id } to stand.undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a payment moved to another day is posted and the move is undone EXPECT undo refused`() {
        // Prepare
        val seed = seed()
        val first = OneTimePlan.input(seed.before.toInput().copy(date = december(28)))
        val id = stand.run { rules.create(first) }
        stand.run {
            journal.recurring.update(id, OneTimePlan.input(seed.before.toInput().copy(date = december(30))))
            rules.post(id, december(30), seed.before.toInput())
        }
        val expected = december(30) to HANDLED

        // Do
        undo()
        val actual = rule(id)?.rule?.startDate to stand.undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the goal before the save is deleted since EXPECT undo refused and nothing taken back`() {
        // Prepare
        val seed = goalSeed()
        val before = checkNotNull(stand.stored(seed.id))
        stand.run {
            journal.operations.update(seed.id, before.toInput().copy(comment = "after"))
            journal.goals.link(seed.id, december(10), seed.second)
            goals.delete(seed.first)
        }
        val expected = "after" to "Не вернуть: цель операции удалена"

        // Do
        undo()
        val actual = stand.stored(seed.id)?.comment to stand.undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z comes while the form is writing EXPECT its save taken back and the edit before kept`() {
        // Prepare
        val seed = seed()
        val edits = stand.koin.get<OperationEdits>()
        stand.run { edits.apply(seed.id, FieldEdit.SetComment("first")).join() }
        val before = checkNotNull(stand.stored(seed.id)).toInput()
        val expected = true to before

        // Do
        val saving = CoroutineScope(Dispatchers.Main).launch { journal.operations.update(seed.id, before.copy(date = december(12))) }
        val taken = edits.undoAfterWrites()
        stand.run { saving.join() }
        stand.dispatcher.scheduler.runCurrent()
        val actual = taken to stand.stored(seed.id)?.toInput()

        // Check
        assertEquals(expected, actual)
    }
}
