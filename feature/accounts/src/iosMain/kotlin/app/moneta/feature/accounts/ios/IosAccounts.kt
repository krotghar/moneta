package app.moneta.feature.accounts.ios

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.text.Words
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.list.equationUi
import app.moneta.feature.accounts.list.missingRatesText
import app.moneta.feature.accounts.logic.AccountItem
import app.moneta.feature.accounts.logic.AccountsSummary
import app.moneta.feature.accounts.logic.capitalLine

/** A row of «Счета» on the iPhone, in the order it is drawn. The heights are estimates at the usual text size. */
internal sealed interface IosAccountsItem : LinkedItem {

    /** «Деньги бюджета» over what they are made of. */
    data class Budget(val total: String, val withHidden: Boolean, val last: Boolean) : IosAccountsItem {
        override val key = "budget"
        override val height = 80f
    }

    /** [alarm] — more is distributed than there is. */
    data class Part(override val key: String, val title: String, val amount: String, val alarm: Boolean, val last: Boolean) : IosAccountsItem {
        override val height = 52f
    }

    data class Header(override val key: String, val title: String, val total: String?) : IosAccountsItem {
        override val height = 51f
    }

    data class Account(val item: AccountItem, val place: RowPlace) : IosAccountsItem {
        override val key = "account-${item.id.value}"
        override val height = 58f
    }

    data class Debts(override val key: String, val title: String, val names: String?, val amount: String?, val place: RowPlace) : IosAccountsItem {
        override val height = 58f
    }

    data class HiddenToggle(val count: Int, val open: Boolean) : IosAccountsItem {
        override val key = "hidden"
        override val height = 52f
    }

    /** [alarm] — an account is missing from the totals. */
    data class Note(override val key: String, val text: String, val alarm: Boolean) : IosAccountsItem {
        override val height = 34f
    }

    data object Empty : IosAccountsItem {
        override val key = "empty"
        override val height = 440f
    }
}

private fun text(money: Money) = formatAmount(money, AmountSign.Auto)

/** «Счета» of the iPhone from the shared summary. [gap] — the difference of the rates once it has settled. */
internal fun iosAccounts(summary: AccountsSummary, gap: Money?, hiddenOpen: Boolean): List<IosAccountsItem> = buildList {
    val empty = summary.inBudget.items.isEmpty() && summary.offBudget.items.isEmpty() && summary.hidden.isEmpty()
    if (empty) add(IosAccountsItem.Empty) else addBudget(summary, gap)
    addAccounts("in", "В бюджете", summary.inBudget.items, text(summary.inBudget.total))
    addAccounts("off", "Учёт, вне бюджета", summary.offBudget.items, text(summary.offBudget.total))
    addDebts(summary)
    if (summary.hidden.isNotEmpty()) {
        add(IosAccountsItem.HiddenToggle(summary.hidden.size, hiddenOpen))
        if (hiddenOpen) summary.hidden.forEachIndexed { index, item -> add(IosAccountsItem.Account(item, RowPlace.of(index, summary.hidden.size))) }
    }
    if (!empty) capitalLine(summary)?.let { add(IosAccountsItem.Note("capital", it.replace(" — ", ": "), alarm = false)) }
}

private fun MutableList<IosAccountsItem>.addBudget(summary: AccountsSummary, gap: Money?) {
    val equation = equationUi(summary)
    val parts = summary.budget?.let { budget ->
        val lacking = budget.free.amountMinor < 0
        listOfNotNull(
            IosAccountsItem.Part(
                "free", if (lacking) "Не хватает" else "Свободно", formatAmount(budget.free, AmountSign.None), alarm = lacking, last = false,
            ),
            part("envelopes", "В конвертах", budget.inEnvelopes - budget.uncategorized - budget.later),
            part("later", "Отложено на следующие месяцы", budget.later).takeIf { budget.later.amountMinor != 0L },
            part("uncategorized", Words.NO_CATEGORY, budget.uncategorized).takeIf { budget.uncategorized.amountMinor != 0L },
            gap?.let { part("gap", "Разница курсов", it) },
        )
    }.orEmpty()
    add(IosAccountsItem.Budget(text(equation.total), equation.withHidden, last = parts.isEmpty()))
    parts.forEachIndexed { index, part -> add(part.copy(last = index == parts.lastIndex)) }
    missingRatesText(summary)?.let { add(IosAccountsItem.Note("rates", it, alarm = true)) }
}

private fun part(key: String, title: String, amount: Money) = IosAccountsItem.Part(key, title, text(amount), alarm = false, last = false)

private fun MutableList<IosAccountsItem>.addAccounts(key: String, title: String, items: List<AccountItem>, total: String) {
    if (items.isEmpty()) return
    add(IosAccountsItem.Header(key, title, total))
    items.forEachIndexed { index, item -> add(IosAccountsItem.Account(item, RowPlace.of(index, items.size))) }
}

private fun MutableList<IosAccountsItem>.addDebts(summary: AccountsSummary) {
    val debts = summary.debts ?: return
    add(IosAccountsItem.Header("debts", "Долги", null))
    val rows = listOfNotNull(
        // The names and not the sums: a debt without a rate is still a debt.
        Triple(Words.OWED_TO_ME, debts.namesOwedToMe, debts.owedToMe).takeIf { debts.namesOwedToMe.isNotEmpty() },
        Triple(Words.I_OWE, debts.namesIOwe, debts.iOwe).takeIf { debts.namesIOwe.isNotEmpty() },
    )
    if (rows.isEmpty()) add(IosAccountsItem.Debts("settled", "Все рассчитались", null, null, RowPlace.Single))
    rows.forEachIndexed { index, (title, names, sum) ->
        add(IosAccountsItem.Debts(title, title, names, text(sum), RowPlace.of(index, rows.size)))
    }
}
