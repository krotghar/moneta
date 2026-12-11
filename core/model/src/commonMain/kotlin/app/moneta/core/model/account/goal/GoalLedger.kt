package app.moneta.core.model.account.goal

import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.plan.GoalProgress
import app.moneta.core.model.account.plan.monthlyContributionMinor
import app.moneta.core.model.account.plan.progress
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import kotlinx.datetime.LocalDate

/** A goal with the money in it now. [monthlyNeedMinor] — how much a month brings it to the target by its date. */
data class GoalState(
    val goal: SavingsGoal,
    val savedMinor: Long,
    val progress: GoalProgress,
    val monthlyNeedMinor: Long?,
)

/** The goals of one account; [unassignedMinor] is the balance not laid out into any goal (negative: laid out too much). */
data class AccountGoals(
    val accountId: AccountId,
    val goals: List<GoalState>,
    val unassignedMinor: Long,
) {
    val open: List<GoalState> get() = goals.filter { it.goal.closedAt == null }
    val closed: List<GoalState> get() = goals.filter { it.goal.closedAt != null }
}

object GoalLedger {

    /**
     * What each goal of [accountId] holds: its moves in the order they were written, so a withdrawal entered with an
     * earlier date takes from what the goal held when it was entered, as the entry form showed. A move linked to an
     * operation takes the operation's effect on the account; a withdrawal takes no more than the goal holds — the rest
     * comes from the unassigned money (decision 8.7). A deleted operation or one moved to another account counts nothing.
     */
    fun of(
        accountId: AccountId,
        balanceMinor: Long,
        goals: List<SavingsGoal>,
        moves: List<GoalMove>,
        operations: Map<OperationId, Operation>,
        today: LocalDate,
        /** «нужно в месяц» is rounded up to a multiple of it. */
        needStepMinor: Long,
    ): AccountGoals {
        val own = goals.filter { it.accountId == accountId }.sortedWith(compareBy({ it.sortOrder }, { it.meta.createdAt }))
        val byGoal = moves.groupBy { it.goalId }
        val states = own.map { goal ->
            val saved = savedOf(byGoal[goal.id].orEmpty(), accountId, operations)
            val target = AccountGoal(goal.targetMinor, goal.targetDate)
            GoalState(
                goal = goal,
                savedMinor = saved,
                progress = progress(saved, target),
                monthlyNeedMinor = if (goal.closedAt == null) {
                    monthlyContributionMinor(saved.coerceAtLeast(0), target, today, null, needStepMinor)
                } else {
                    null
                },
            )
        }
        return AccountGoals(accountId, states, balanceMinor - states.sumOf { it.savedMinor })
    }

    fun savedOf(moves: List<GoalMove>, accountId: AccountId, operations: Map<OperationId, Operation>): Long {
        var saved = 0L
        for (move in moves.sortedWith(compareBy({ it.meta.createdAt }, { it.date }))) {
            val own = move.amountMinor
            saved += if (own != null) {
                own
            } else {
                val effect = operations[move.operationId]?.let { effectOn(it.details, accountId) } ?: 0L
                if (effect < 0) -minOf(-effect, saved.coerceAtLeast(0)) else effect
            }
        }
        return saved
    }

    /** How the operation changes the balance of [accountId]: plus for money coming in, minus for going out. */
    fun effectOn(details: OperationDetails, accountId: AccountId): Long = when (details) {
        is OperationDetails.Expense -> if (details.accountId == accountId) -details.amountMinor else 0L
        is OperationDetails.Income -> if (details.accountId == accountId) details.amountMinor else 0L
        is OperationDetails.Debt -> when {
            details.accountId != accountId -> 0L
            details.direction == DebtDirection.GIVEN -> -details.amountMinor
            else -> details.amountMinor
        }
        is OperationDetails.Transfer -> when (accountId) {
            details.toAccountId -> details.toAmountMinor
            details.fromAccountId -> -details.fromAmountMinor
            else -> 0L
        }
    }

    /** How much of a withdrawal of [amountMinor] comes from the goal, the rest from the unassigned money. */
    fun split(savedMinor: Long, amountMinor: Long): Pair<Long, Long> {
        val fromGoal = minOf(amountMinor, savedMinor.coerceAtLeast(0))
        return fromGoal to amountMinor - fromGoal
    }
}
