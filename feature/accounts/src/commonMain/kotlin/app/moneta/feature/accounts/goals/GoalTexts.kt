package app.moneta.feature.accounts.goals

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.plan.progress
import app.moneta.core.model.account.goal.AccountGoals
import app.moneta.core.model.account.goal.GoalLedger
import app.moneta.core.model.account.goal.GoalMove
import app.moneta.core.model.account.goal.GoalState
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.accounts.logic.GoalStripUi
import app.moneta.feature.accounts.logic.plainAmount
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

private val monthsDative = listOf(
    "январю", "февралю", "марту", "апрелю", "маю", "июню",
    "июлю", "августу", "сентябрю", "октябрю", "ноябрю", "декабрю",
)

/** One goal on the account card: bar, «60 %» and «900 000 из 1 500 000 · к июню · ≈ 100 000 в месяц». */
internal data class GoalRowUi(
    val id: SavingsGoalId,
    val name: String,
    val percent: Int,
    val percentText: String,
    val line: String,
    val reached: Boolean,
)

/** The goals block of an account outside the budget (8.7). */
internal data class GoalsBlockUi(
    val open: List<GoalRowUi>,
    val closed: List<GoalRowUi>,
    /** «Не разложено · 80 000 ֏»; «Разложено больше, чем на счёте, на N» when more is laid out than the account holds. */
    val unassigned: String,
    val unassignedNegative: Boolean,
    val canSplit: Boolean,
)

/** One line of a goal's history: «3 декабря · Перевод · +50 000 ֏». */
internal data class GoalHistoryRowUi(val date: String, val title: String, val amount: String)

internal object GoalTexts {

    fun block(goals: AccountGoals, currency: CurrencyCode, today: LocalDate): GoalsBlockUi = GoalsBlockUi(
        open = goals.open.map { row(it, currency, today) },
        closed = goals.closed.map { row(it, currency, today) },
        unassigned = if (goals.unassignedMinor < 0) {
            "Разложено больше, чем на счёте, на ${formatAmount(Money(-goals.unassignedMinor, currency), AmountSign.None)}"
        } else {
            "Не разложено · ${formatAmount(Money(goals.unassignedMinor, currency), AmountSign.Auto)}"
        },
        unassignedNegative = goals.unassignedMinor < 0,
        canSplit = goals.open.isNotEmpty() && goals.unassignedMinor > 0,
    )

    fun row(state: GoalState, currency: CurrencyCode, today: LocalDate): GoalRowUi {
        val goal = state.goal
        val date = goal.targetDate
        val saved = "${plainAmount(state.savedMinor, currency)} из ${plainAmount(goal.targetMinor, currency)}"
        val tail = when {
            state.progress.reached -> "цель достигнута"
            date == null -> "без срока"
            date < today -> "срок прошёл"
            else -> listOfNotNull(
                "к ${untilText(date, today)}",
                state.monthlyNeedMinor?.takeIf { it > 0 }?.let { "≈ ${plainAmount(it, currency)} в месяц" },
            ).joinToString(" · ")
        }
        return GoalRowUi(goal.id, goal.name, state.progress.percent, "${state.progress.percent} %", "$saved · $tail", state.progress.reached)
    }

    /** «июню», «июню 2028» when more than a year away. */
    private fun untilText(date: LocalDate, today: LocalDate): String {
        val month = monthsDative[date.month.ordinal]
        return if (date > today.plus(12, DateTimeUnit.MONTH)) "$month ${date.year}" else month
    }

    /**
     * The bar under an account row in «Счета»: the open goals together. One goal — `Отпуск · 60 % из 1 500 000`,
     * several — `2 цели · 45 %`; null without open goals.
     */
    fun strip(states: List<GoalState>, currency: CurrencyCode): GoalStripUi? {
        val open = states.filter { it.goal.closedAt == null }
        if (open.isEmpty()) return null
        val target = open.sumOf { it.goal.targetMinor }
        val saved = open.sumOf { it.savedMinor.coerceIn(0, it.goal.targetMinor) }
        val total = progress(saved, AccountGoal(target, null))
        val single = open.singleOrNull()
        val caption = when {
            single != null && total.reached -> "${single.goal.name} · цель достигнута"
            single != null -> "${single.goal.name} · ${total.percent}\u00A0% из ${plainAmount(target, currency)}"
            total.reached -> "${open.size} ${ruPlural(open.size, "цель", "цели", "целей")} · достигнуты"
            else -> "${open.size} ${ruPlural(open.size, "цель", "цели", "целей")} · ${total.percent}\u00A0%"
        }
        return GoalStripUi(total.percent / 100f, caption)
    }

    /**
     * The history of a goal, newest first. A hand move is «Положено» or «Взято»; a move linked to an operation shows
     * the operation's kind and what it did to the goal: a withdrawal counts only what the goal held then, the rest came
     * from the unassigned money (as in [GoalLedger.savedOf]). A deleted operation is left out: it counts nothing.
     */
    fun history(
        moves: List<GoalMove>,
        operations: Map<OperationId, Operation>,
        state: GoalState,
        currency: CurrencyCode,
    ): List<GoalHistoryRowUi> {
        var saved = 0L
        val rows = mutableListOf<Pair<GoalMove, GoalHistoryRowUi>>()
        moves.filter { it.goalId == state.goal.id }.sortedWith(compareBy({ it.meta.createdAt }, { it.date })).forEach { move ->
            val own = move.amountMinor
            val operation = move.operationId?.let { operations[it] }
            val (title, amount) = when {
                own != null -> (if (own >= 0) "Положено" else "Взято") to own
                operation == null -> return@forEach
                else -> {
                    val effect = GoalLedger.effectOn(operation.details, state.goal.accountId)
                    kindText(operation.details) to if (effect < 0) -GoalLedger.split(saved, -effect).first else effect
                }
            }
            saved += amount
            rows += move to GoalHistoryRowUi(RuDates.dayMonth(move.date), title, formatAmount(Money(amount, currency), AmountSign.Explicit))
        }
        return rows.sortedWith(compareByDescending<Pair<GoalMove, GoalHistoryRowUi>> { it.first.date }.thenByDescending { it.first.meta.createdAt })
            .map { it.second }
    }

    private fun kindText(details: OperationDetails): String = when (details) {
        is OperationDetails.Expense -> "Расход"
        is OperationDetails.Income -> "Доход"
        is OperationDetails.Transfer -> "Перевод"
        is OperationDetails.Debt -> "Долг"
    }
}
