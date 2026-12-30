package app.moneta.feature.accounts.list

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.table.MtCellScope
import app.moneta.core.designsystem.table.MtTableColumn
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.logic.AccountsTableRow
import app.moneta.feature.accounts.logic.typeLabel
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

private object Column {
    const val NAME = "name"
    const val TYPE = "type"
    const val IN = "in"
    const val OUT = "out"
    const val BALANCE = "balance"
    const val MAIN = "main"
}

private const val NOTHING = "—"
private const val OWES_ME = "мне должны"
private const val I_OWE = "я должен"
private const val SETTLED = "рассчитались"

internal class AccountsColors(val avatar: Color, val income: Color)

/** «В драмах»: the name of the main currency. */
internal fun inMainTitle(main: CurrencyCode): String = "В " + when (main.value) {
    "AMD" -> "драмах"
    "USD" -> "долларах"
    "EUR" -> "евро"
    "RUB" -> "рублях"
    else -> main.value
}

/** An amount without its currency sign: the column says what it is, the balance next to it names the currency. */
private fun bare(money: Money, sign: AmountSign, wholeUnits: Boolean = false): String =
    formatAmount(money, sign, wholeUnits).substringBeforeLast('\u00A0')

private fun monthWord(today: LocalDate?): String =
    today?.let { ", " + RuDates.monthName(YearMonth(it.year, it.month), it.year).take(3).lowercase() }.orEmpty()

internal fun accountsColumns(
    size: WideSize,
    main: CurrencyCode,
    today: LocalDate?,
    colors: AccountsColors,
    month: () -> AccountsMonth?,
): List<MtTableColumn<AccountsTableRow>> {
    val inMain = size >= WideSize.Large
    // Totals of the groups are in the main currency: in its own column where there is one.
    val totalColumn = if (inMain) Column.MAIN else Column.BALANCE

    fun MtCellScope.total(row: AccountsTableRow.Group, column: String) {
        val total = row.total ?: return
        if (column == totalColumn) text(formatAmount(total, if (row.signed) AmountSign.Explicit else AmountSign.Auto))
    }

    fun turnover(key: String, title: String, income: Boolean) = MtTableColumn<AccountsTableRow>(key, title, min = 96.dp, end = true) { row ->
        if (row !is AccountsTableRow.Account) return@MtTableColumn
        val turnover = row.turnover ?: return@MtTableColumn
        val minor = if (income) turnover.inMinor else turnover.outMinor
        if (minor == 0L) {
            text(NOTHING, muted)
        } else {
            val money = Money(minor, row.item.balance.currency)
            text(bare(money, if (income) AmountSign.Plus else AmountSign.Minus), if (income) colors.income else content)
        }
    }

    return buildList {
        add(
            MtTableColumn<AccountsTableRow>(
                Column.NAME,
                "Счёт",
                min = 180.dp,
                weight = 1f,
                hint = { (it as? AccountsTableRow.Account)?.item?.goal?.caption },
            ) { row ->
                when (row) {
                    is AccountsTableRow.Group -> {
                        if (row.fold != null) icon(if (row.expanded) "expand_more" else "chevron_right")
                        text(row.title)
                    }
                    is AccountsTableRow.Account -> {
                        val item = row.item
                        val flag = item.goal != null
                        val label = OFF_BUDGET_LABEL.takeIf { row.hidden && item.offBudgetLabel }
                        var keep = if (flag) 25.dp else 0.dp
                        if (label != null) keep += tagWidth(label)
                        avatar(item.icon, content, circle = colors.avatar)
                        text(item.name, keep = keep)
                        if (flag) icon("flag", size = 16.dp)
                        if (label != null) tag(label)
                    }
                    is AccountsTableRow.Person -> {
                        val saldo = row.debt.saldo.amountMinor
                        val label = if (saldo > 0) OWES_ME else if (saldo < 0) I_OWE else SETTLED
                        avatar("person", content, circle = colors.avatar)
                        text(row.debt.name, keep = tagWidth(label) + 8.dp)
                        text(label, muted)
                    }
                }
            },
        )
        if (size >= WideSize.ExtraLarge) {
            add(
                MtTableColumn<AccountsTableRow>(Column.TYPE, "Вид", min = 90.dp) { row ->
                    if (row !is AccountsTableRow.Account) return@MtTableColumn
                    month()?.accounts?.get(row.item.id)?.let { text(typeLabel(it.type), muted) }
                },
            )
        }
        add(turnover(Column.IN, "Пришло${monthWord(today)}", income = true))
        add(turnover(Column.OUT, "Ушло${monthWord(today)}", income = false))
        add(
            MtTableColumn<AccountsTableRow>(Column.BALANCE, "Остаток", min = 130.dp, end = true) { row ->
                when (row) {
                    is AccountsTableRow.Group -> total(row, Column.BALANCE)
                    is AccountsTableRow.Account -> {
                        val item = row.item
                        val overspent = item.balance.amountMinor < 0 && !item.neutralBalance
                        text(formatAmount(item.balance, AmountSign.Auto), if (overspent) error else content)
                    }
                    is AccountsTableRow.Person -> text(formatAmount(row.debt.saldo, AmountSign.Auto))
                }
            },
        )
        if (inMain) {
            add(
                MtTableColumn<AccountsTableRow>(Column.MAIN, inMainTitle(main), min = 136.dp, end = true) { row ->
                    val converted = when (row) {
                        is AccountsTableRow.Group -> return@MtTableColumn total(row, Column.MAIN)
                        is AccountsTableRow.Account -> row.item.converted
                        is AccountsTableRow.Person -> row.debt.converted
                    }
                    if (converted != null) text("≈ " + bare(converted, AmountSign.Auto, wholeUnits = true), muted)
                },
            )
        }
    }
}

/** What a screen reader hears of a row. */
internal fun AccountsTableRow.description(): String = when (this) {
    is AccountsTableRow.Group -> listOfNotNull(title, total?.let { formatAmount(it, AmountSign.Auto) }).joinToString(", ")
    is AccountsTableRow.Account -> "${item.name}, ${formatAmount(item.balance, AmountSign.Auto)}"
    is AccountsTableRow.Person -> "${debt.name}, ${formatAmount(debt.saldo, AmountSign.Auto)}"
}
