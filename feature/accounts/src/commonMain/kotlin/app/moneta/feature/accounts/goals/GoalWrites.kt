package app.moneta.feature.accounts.goals

import app.moneta.core.model.account.goal.AccountGoals
import app.moneta.core.model.account.goal.SavingsGoal
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.goal.SavingsGoalInput

/** One write of a goal card; [AccountGoalsViewModel.submit] performs it and records how to take it back. */
internal sealed interface GoalWrite {
    data class Create(val input: SavingsGoalInput) : GoalWrite

    data class Update(val id: SavingsGoalId, val input: SavingsGoalInput) : GoalWrite

    data class Close(val id: SavingsGoalId, val closed: Boolean) : GoalWrite

    data class Delete(val id: SavingsGoalId) : GoalWrite

    /** [check] says why the typed amounts no longer fit the goals as they are just before the write. */
    class Move(val text: String, val amounts: Map<SavingsGoalId, Long>, val check: (AccountGoals) -> String?) : GoalWrite
}

internal fun SavingsGoal.input() = SavingsGoalInput(name, targetMinor, targetDate)

internal const val GOALS_CHANGED = "Цели изменились на другом устройстве — проверьте суммы"
