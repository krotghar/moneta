package app.moneta.core.model.account.goal

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlin.jvm.JvmInline
import kotlin.time.Instant
import kotlin.uuid.Uuid

@JvmInline
value class SavingsGoalId(val value: Uuid)

@JvmInline
value class GoalMoveId(val value: Uuid)

/**
 * A goal envelope of an account outside the budget: what the money on the account is saved for. Amounts are in the
 * account currency; the money in it is the sum of its [GoalMove]s ([GoalLedger]).
 */
data class SavingsGoal(
    val id: SavingsGoalId,
    val accountId: AccountId,
    val name: String,
    val targetMinor: Long,
    val targetDate: LocalDate?,
    val sortOrder: Int,
    /** Closed goals keep their history and are shown apart; a closed goal holds no money. */
    val closedAt: Instant?,
    val meta: RecordMeta,
)

data class SavingsGoalInput(val name: String, val targetMinor: Long, val targetDate: LocalDate?) {
    init {
        if (name.isBlank()) throw DomainException.InvalidInput("Goal name must not be blank")
        if (targetMinor <= 0) throw DomainException.InvalidInput("Goal amount must be positive")
    }
}

/**
 * Money going into a goal or out of it. Linked to an operation ([operationId]) it has no amount of its own: the
 * operation's effect on the goal's account is taken, so editing or deleting the operation moves the goal too.
 * Without an operation it is a hand move ([amountMinor], signed): from the unassigned money or another goal.
 */
data class GoalMove(
    val id: GoalMoveId,
    val goalId: SavingsGoalId,
    val date: LocalDate,
    val amountMinor: Long?,
    val operationId: OperationId?,
    val meta: RecordMeta,
) {
    init {
        if ((amountMinor == null) == (operationId == null)) {
            throw DomainException.InvalidInput("A goal move has either an amount or an operation")
        }
        if (amountMinor == 0L) throw DomainException.InvalidInput("A goal move amount must not be zero")
    }
}
