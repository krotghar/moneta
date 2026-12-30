package app.moneta.feature.accounts.logic

import app.moneta.core.designsystem.table.MtRowKind
import app.moneta.core.designsystem.text.Words
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.Money

/** What a click on a group row opens or folds. */
internal enum class TableFold { Settled, Hidden }

internal sealed interface AccountsTableRow {
    /** Unique in the table: a repeated key brings the list down. */
    val key: String

    /** [total] is in the main currency; [signed] — with «+» when positive. [expanded] matters only with [fold]. */
    data class Group(
        override val key: String,
        val title: String,
        val total: Money? = null,
        val signed: Boolean = false,
        val fold: TableFold? = null,
        val expanded: Boolean = false,
    ) : AccountsTableRow

    /** [turnover] is `null` until it is counted; [hidden] — a row under «Скрытые и закрытые». */
    data class Account(val item: AccountItem, val turnover: Turnover?, val hidden: Boolean) : AccountsTableRow {
        override val key: String get() = accountRowKey(item.id.value.toString())
    }

    data class Person(val debt: DebtItem) : AccountsTableRow {
        override val key: String get() = personRowPrefix(debt.payeeId.value.toString()) + debt.saldo.currency.value
    }
}

internal fun AccountsTableRow.kind() = if (this is AccountsTableRow.Group) MtRowKind.Group else MtRowKind.Row

internal fun accountRowKey(accountId: String): String = "a:$accountId"

/** A person has a row for each currency. */
internal fun personRowPrefix(payeeId: String): String = "p:$payeeId:"

internal object AccountsTableRows {

    /** [turnover] is `null` while it is loading. */
    fun of(
        summary: AccountsSummary,
        turnover: Map<AccountId, Turnover>?,
        hiddenShown: Boolean,
        settledShown: Boolean,
    ): List<AccountsTableRow> = buildList {
        fun account(item: AccountItem, hidden: Boolean) =
            AccountsTableRow.Account(item, turnover?.let { it[item.id] ?: Turnover(0, 0) }, hidden)

        fun group(key: String, title: String, group: AccountGroup) {
            if (group.items.isEmpty()) return
            add(AccountsTableRow.Group(key, title, group.total))
            group.items.forEach { add(account(it, hidden = false)) }
        }
        group("g:budget", BUDGET_GROUP, summary.inBudget)
        group("g:off", OFF_BUDGET_GROUP, summary.offBudget)

        summary.debts?.let { debts ->
            add(AccountsTableRow.Group("g:debts", DEBTS_GROUP, debts.net, signed = true))
            val people = debts.items.groupBy { it.payeeId }.values
            val (settled, open) = people.partition { balances -> balances.all { it.saldo.amountMinor == 0L } }
            open.forEach { balances ->
                balances.filter { it.saldo.amountMinor != 0L }.forEach { add(AccountsTableRow.Person(it)) }
            }
            if (settled.isNotEmpty()) {
                add(AccountsTableRow.Group("g:settled", "$SETTLED_GROUP · ${settled.size}", fold = TableFold.Settled, expanded = settledShown))
                if (settledShown) settled.forEach { add(AccountsTableRow.Person(it.first())) }
            }
        }

        if (summary.hidden.isNotEmpty()) {
            add(AccountsTableRow.Group("g:hidden", "$HIDDEN_GROUP · ${summary.hidden.size}", fold = TableFold.Hidden, expanded = hiddenShown))
            if (hiddenShown) summary.hidden.forEach { add(account(it, hidden = true)) }
        }

        capitalLine(summary)?.let { add(AccountsTableRow.Group("g:total", it.substringBefore(" — "), summary.capital)) }
    }

    private const val BUDGET_GROUP = "В бюджете"
    private const val OFF_BUDGET_GROUP = "Вне бюджета"
    private const val DEBTS_GROUP = "Долги"
    private const val SETTLED_GROUP = "Рассчитались"
    private const val HIDDEN_GROUP = Words.HIDDEN_ACCOUNTS
}
