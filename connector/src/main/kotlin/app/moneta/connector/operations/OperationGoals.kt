package app.moneta.connector.operations

import app.moneta.connector.tool.Args
import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.normalize
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.goal.SavingsGoal
import app.moneta.core.model.operation.OperationKind
import kotlinx.coroutines.flow.first

private const val NO_GOAL = "none"

/** Счёт, чьи цели пополняет или тратит операция, и его открытые цели. */
private class GoalSide(val account: Account, val open: List<SavingsGoal>)

/** Цели есть только у счетов вне бюджета; у перевода сначала «Куда», потом «Откуда» — как на экране ввода. */
private fun goalSide(draft: OperationDraft, goals: List<SavingsGoal>): GoalSide? {
    val candidates = when (draft.kind) {
        OperationKind.TRANSFER -> listOfNotNull(draft.toAccount, draft.account)
        OperationKind.EXPENSE, OperationKind.INCOME -> listOf(draft.account)
        OperationKind.DEBT -> emptyList()
    }
    return candidates.filterNot { it.inBudget }
        .map { account -> GoalSide(account, goals.filter { it.accountId == account.id && it.closedAt == null }) }
        .firstOrNull { it.open.isNotEmpty() }
}

/** Названная цель; `null` — не передана, пустая или "none". */
internal fun Args.goalName(): String? = text("goal")?.takeIf { normalize(it) != NO_GOAL }

/** [goal] `null` — операция не относится ни к одной цели. */
internal class GoalPlan(val goal: SavingsGoal?, val note: String? = null)

/** Цель новой операции: названная или единственная открытая. */
internal suspend fun ToolContext.newGoal(args: Args, draft: OperationDraft): GoalPlan {
    if (args.text("goal") != null) return namedGoal(args, draft)
    val side = goalSide(draft, goals.observeGoals().first()) ?: return GoalPlan(null)
    side.open.singleOrNull()?.let { return GoalPlan(it) }
    val names = side.open.joinToString { "«${cleanText(it.name)}»" }
    return GoalPlan(
        null,
        "На счёте «${cleanText(side.account.name)}» несколько целей: $names. Операция не отнесена ни к одной; " +
            "если нужно, передай goal через update_operation",
    )
}

/** Цель из параметра; пустой `goal` и "none" — не относить. */
internal suspend fun ToolContext.namedGoal(args: Args, draft: OperationDraft): GoalPlan {
    val text = args.goalName() ?: return GoalPlan(null)
    val side = goalSide(draft, goals.observeGoals().first()) ?: throw ToolError("У счетов этой операции нет открытых целей")
    val goal = exactGoal(text)
    if (side.open.none { it.id == goal.id }) {
        throw ToolError("Цель «${cleanText(goal.name)}» не относится к счёту «${cleanText(side.account.name)}»")
    }
    return GoalPlan(goal)
}
