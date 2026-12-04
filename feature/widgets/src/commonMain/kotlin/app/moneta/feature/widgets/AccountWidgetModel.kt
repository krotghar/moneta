package app.moneta.feature.widgets

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountBalance
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.Money

/** A budget account as the widget shows it; [balance] is in the account currency. */
data class AccountLine(val id: AccountId, val name: String, val type: AccountType, val balance: Money)

/** Budget accounts in the app order (by name, as «Счета»): not archived, in the budget; no balance row → start balance. */
fun accountLinesOf(accounts: List<Account>, balances: List<AccountBalance>): List<AccountLine> {
    val byId = balances.associate { it.accountId to it.balance }
    return accounts
        .filter { !it.archived && it.inBudget }
        .map { AccountLine(it.id, it.name, it.type, byId[it.id] ?: it.startBalance) }
}

/** The account of the instance: the stored one while it is a budget account, else the first one; null — none. */
fun resolveAccount(lines: List<AccountLine>, storedId: String?): AccountLine? =
    lines.firstOrNull { it.id.value.toString() == storedId } ?: lines.firstOrNull()

/** The id to store after a tap on the name: the one after the shown account, round; null — no budget accounts. */
fun nextAccountId(lines: List<AccountLine>, storedId: String?): AccountId? {
    val shown = resolveAccount(lines, storedId) ?: return null
    val index = lines.indexOf(shown)
    return lines[(index + 1) % lines.size].id
}

sealed interface AccountWidgetUi {
    val plusDescription: String

    data class Shown(
        val accountId: AccountId,
        val name: String,
        val type: AccountType,
        val balance: String,
        /** Below zero and not hidden: the error color. */
        val negative: Boolean,
        val hidden: Boolean,
        val nameDescription: String,
        val balanceDescription: String,
        override val plusDescription: String,
    ) : AccountWidgetUi

    data object NoAccounts : AccountWidgetUi {
        const val NAME = "Нет счетов в бюджете"
        override val plusDescription = "Новый расход"
    }
}

fun accountWidgetUi(lines: List<AccountLine>, storedId: String?, hidden: Boolean): AccountWidgetUi {
    val line = resolveAccount(lines, storedId) ?: return AccountWidgetUi.NoAccounts
    val balance = widgetAmount(line.balance, hidden, AmountSign.Auto, wholeUnits = false)
    return AccountWidgetUi.Shown(
        accountId = line.id,
        name = line.name,
        type = line.type,
        balance = balance,
        negative = line.balance.amountMinor < 0 && !hidden,
        hidden = hidden,
        nameDescription = "Счёт ${line.name}. Нажмите, чтобы переключить на следующий",
        balanceDescription = if (hidden) "Баланс скрыт. Нажмите, чтобы показать" else "Баланс $balance",
        plusDescription = "Новый расход с ${line.name}",
    )
}
