package app.moneta.feature.accounts.logic

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.GoalLedger
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.accountIds

/** Money that came into an account and went out of it, both in its currency and not negative. */
data class Turnover(val inMinor: Long, val outMinor: Long)

internal object AccountTurnover {

    /** A transfer between two of [accountIds] goes out of one and comes into the other, each in its own currency. */
    fun of(operations: List<Operation>, accountIds: Set<AccountId>): Map<AccountId, Turnover> {
        val result = mutableMapOf<AccountId, Turnover>()
        for (operation in operations) {
            for (id in operation.details.accountIds()) {
                if (id !in accountIds) continue
                val effect = GoalLedger.effectOn(operation.details, id)
                val before = result[id] ?: Turnover(0, 0)
                result[id] = Turnover(
                    inMinor = before.inMinor + effect.coerceAtLeast(0),
                    outMinor = before.outMinor - effect.coerceAtMost(0),
                )
            }
        }
        return result
    }
}
