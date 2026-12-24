package app.moneta.connector.goals

import app.moneta.connector.tool.ToolContext
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.goal.AccountGoals
import app.moneta.core.model.account.goal.GoalLedger
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.operation.OperationFilter
import kotlinx.coroutines.flow.first

private val ROUGH_CURRENCIES = setOf("AMD", "RUB")

/** Копия шага «в месяц» экрана целей: тот модуль тянет Compose. */
private fun goalStepMinor(currency: CurrencyCode): Long {
    var unit = 1L
    repeat(CurrencyMinorUnits.of(currency)) { unit *= 10 }
    return unit * if (currency.value in ROUGH_CURRENCIES) 1_000 else 10
}

/** Цели счёта так, как их считает карточка счёта в приложении. */
internal suspend fun ToolContext.accountGoals(account: Account): AccountGoals {
    val day = today()
    val own = goals.observeGoals().first().filter { it.accountId == account.id }
    val ids = own.map { it.id }.toSet()
    val moves = goals.observeMoves().first().filter { it.goalId in ids }
    val byId = operations.observeOperations(OperationFilter(accountId = account.id)).first().associateBy { it.id }
    val balance = accounts.observeBalances(day).first().firstOrNull { it.accountId == account.id }?.balance
        ?: account.startBalance
    return GoalLedger.of(account.id, balance.amountMinor, own, moves, byId, day, goalStepMinor(account.currency))
}
