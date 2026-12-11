package app.moneta.feature.accounts.goals

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.goal.AccountGoals
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money

/**
 * «Разложить» (from the unassigned money, [source] null) and «Переложить» (from the goal [source]): plus amounts typed
 * for the destinations. A null key of the typed map is «Не разложено», a destination only when taking from a goal.
 */
internal object GoalSplit {

    /** What the source holds before the typed amounts. */
    fun sourceMinor(goals: AccountGoals, source: SavingsGoalId?): Long =
        if (source == null) goals.unassignedMinor else goals.goals.firstOrNull { it.goal.id == source }?.savedMinor ?: 0L

    /** What stays in the source after the typed amounts. */
    fun leftMinor(goals: AccountGoals, source: SavingsGoalId?, typed: Map<SavingsGoalId?, Long>): Long =
        sourceMinor(goals, source) - destinations(source, typed).values.sum()

    /** The moves to write in one go: the goals given money and, from a goal, the source with the whole sum taken. */
    fun moves(source: SavingsGoalId?, typed: Map<SavingsGoalId?, Long>): Map<SavingsGoalId, Long> {
        val amounts = destinations(source, typed)
        val toGoals = buildMap { amounts.forEach { (id, amount) -> if (id != null) put(id, amount) } }
        if (source == null || amounts.isEmpty()) return toGoals
        return toGoals + (source to -amounts.values.sum())
    }

    /** Why the typed amounts cannot be saved; null when they can. */
    fun error(goals: AccountGoals, source: SavingsGoalId?, typed: Map<SavingsGoalId?, Long>, currency: CurrencyCode): String? {
        val amounts = destinations(source, typed)
        if (amounts.values.any { it < 0 }) return "Сумма — больше нуля"
        val available = sourceMinor(goals, source).coerceAtLeast(0)
        if (amounts.values.sum() <= available) return null
        val name = goals.goals.firstOrNull { it.goal.id == source }?.goal?.name
        val money = formatAmount(Money(available, currency), AmountSign.Auto)
        return if (name == null) "Не разложено только $money" else "В «$name» только $money"
    }

    /** «Убрать из целей»: the typed amounts leave their goals for the unassigned money. */
    fun takeBackMoves(typed: Map<SavingsGoalId, Long>): Map<SavingsGoalId, Long> =
        typed.filterValues { it != 0L }.mapValues { (_, amount) -> -amount }

    /** What is still laid out above the balance after taking the typed amounts back; 0 when nothing is. */
    fun overMinor(goals: AccountGoals, typed: Map<SavingsGoalId, Long>): Long =
        (-goals.unassignedMinor - typed.values.sum()).coerceAtLeast(0)

    /** Why the amounts cannot be taken back; null when they can. A goal gives no more than it holds. */
    fun takeBackError(goals: AccountGoals, typed: Map<SavingsGoalId, Long>, currency: CurrencyCode): String? {
        if (typed.values.any { it < 0 }) return "Сумма — больше нуля"
        val short = goals.goals.firstOrNull { state -> (typed[state.goal.id] ?: 0L) > state.savedMinor.coerceAtLeast(0) } ?: return null
        return "В «${short.goal.name}» только ${formatAmount(Money(short.savedMinor.coerceAtLeast(0), currency), AmountSign.Auto)}"
    }

    private fun destinations(source: SavingsGoalId?, typed: Map<SavingsGoalId?, Long>): Map<SavingsGoalId?, Long> =
        typed.filter { (id, amount) -> amount != 0L && id != source && (source != null || id != null) }
}
