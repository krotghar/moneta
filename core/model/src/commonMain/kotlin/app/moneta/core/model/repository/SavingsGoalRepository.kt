package app.moneta.core.model.repository

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.GoalMove
import app.moneta.core.model.account.goal.SavingsGoal
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.operation.OperationId
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

/** Goal envelopes of accounts outside the budget and the money moved into and out of them (8.7). */
interface SavingsGoalRepository {
    /** Alive goals, closed ones included. */
    fun observeGoals(): Flow<List<SavingsGoal>>

    /** Alive moves. */
    fun observeMoves(): Flow<List<GoalMove>>

    /** Only for an account outside the budget; the goal goes to the end of the account's list. */
    suspend fun create(accountId: AccountId, input: SavingsGoalInput): SavingsGoalId

    suspend fun update(id: SavingsGoalId, input: SavingsGoalInput)

    /** [closed] true closes the goal, false opens it again; the caller makes sure a closed goal holds no money. */
    suspend fun setClosed(id: SavingsGoalId, closed: Boolean)

    /** Only a goal without moves; one with history is closed instead. */
    suspend fun delete(id: SavingsGoalId)

    /** Hand moves of one date in one write: e.g. «Разложить» over several goals or a pair «из Ремонта в Отпуск». */
    suspend fun move(date: LocalDate, amounts: Map<SavingsGoalId, Long>)

    /** The goal [operationId] fills or takes from; null when none. */
    suspend fun goalOf(operationId: OperationId): SavingsGoalId?

    /** Links the operation to [goalId] in place of its earlier goal, or unlinks it with null. */
    suspend fun link(operationId: OperationId, date: LocalDate, goalId: SavingsGoalId?)

    /**
     * Turns the old single goal of an account (3.6, [app.moneta.core.model.account.Account.goal]) into a goal envelope
     * with an id derived from the account's, so every device of the family makes the same record; clears the old goal.
     * Starts at zero: the whole balance is unassigned (decision 8.7).
     */
    suspend fun adoptAccountGoal(accountId: AccountId)
}
