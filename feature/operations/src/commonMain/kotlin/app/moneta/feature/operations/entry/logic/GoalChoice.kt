package app.moneta.feature.operations.entry.logic

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.AccountGoals
import app.moneta.core.model.account.goal.GoalLedger
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money

/** The money of the operation comes into a goal or leaves it. */
internal enum class GoalDirection { In, Out }

/** The account whose goals the operation fills or takes from. */
internal data class GoalSide(val accountId: AccountId, val direction: GoalDirection)

/** A goal the user picked on [accountId]; null [goalId] — «Не разложено». */
internal data class GoalPick(val accountId: AccountId, val goalId: SavingsGoalId?)

internal data class GoalOptionUi(val goalId: SavingsGoalId?, val name: String, val caption: String, val selected: Boolean)

/** «В цель» / «Из цели» under the accounts (8.7). */
internal data class GoalRowUi(
    val label: String,
    val options: List<GoalOptionUi>,
    /** «из цели N, ещё M из не разложенного» when the withdrawal is bigger than the goal holds. */
    val note: String? = null,
)

internal object GoalChoice {

    const val UNASSIGNED_NAME = "Не разложено"

    /**
     * Where the goals of the operation are: a transfer fills the goals of «Куда» and takes from those of «Откуда» when
     * «Куда» has none; an income fills and an expense takes from its account. Only an account with open goals counts.
     */
    fun side(kind: EntryKind, accountId: AccountId?, toAccountId: AccountId?, goals: Map<AccountId, AccountGoals>): GoalSide? {
        fun hasGoals(id: AccountId?) = id != null && goals[id]?.open?.isNotEmpty() == true
        return when (kind) {
            EntryKind.Transfer -> when {
                hasGoals(toAccountId) -> GoalSide(requireNotNull(toAccountId), GoalDirection.In)
                hasGoals(accountId) -> GoalSide(requireNotNull(accountId), GoalDirection.Out)
                else -> null
            }
            EntryKind.Income -> accountId?.takeIf(::hasGoals)?.let { GoalSide(it, GoalDirection.In) }
            EntryKind.Expense -> accountId?.takeIf(::hasGoals)?.let { GoalSide(it, GoalDirection.Out) }
        }
    }

    /**
     * The goal the operation goes to: the user's pick on this account; else the goal it was linked to, if that goal is
     * on this account; else, for a new operation ([defaultToSingle]), the only open goal; else «Не разложено».
     */
    fun resolve(side: GoalSide, pick: GoalPick?, linked: SavingsGoalId?, goals: AccountGoals, defaultToSingle: Boolean = true): SavingsGoalId? {
        if (pick != null && pick.accountId == side.accountId) return pick.goalId
        if (linked != null && goals.goals.any { it.goal.id == linked }) return linked
        return if (defaultToSingle) goals.open.singleOrNull()?.goal?.id else null
    }

    /** [effectMinor] — how the typed operation changes the account: minus for a withdrawal. */
    fun row(side: GoalSide, selected: SavingsGoalId?, goals: AccountGoals, currency: CurrencyCode, effectMinor: Long = 0): GoalRowUi {
        fun money(minor: Long) = formatAmount(Money(minor, currency), AmountSign.Auto)
        val shown = goals.goals.filter { it.goal.closedAt == null || it.goal.id == selected }
        val options = shown.map { state ->
            GoalOptionUi(state.goal.id, state.goal.name, "в цели ${money(state.savedMinor)}", state.goal.id == selected)
        } + GoalOptionUi(null, UNASSIGNED_NAME, money(goals.unassignedMinor), selected == null)
        val saved = goals.goals.firstOrNull { it.goal.id == selected }?.savedMinor
        val note = if (saved != null && effectMinor < 0) {
            val (fromGoal, rest) = GoalLedger.split(saved, -effectMinor)
            if (rest > 0) "из цели ${money(fromGoal)}, ещё ${money(rest)} из не разложенного" else null
        } else {
            null
        }
        return GoalRowUi(if (side.direction == GoalDirection.In) "В цель" else "Из цели", options, note)
    }
}
