package app.moneta.feature.debts.ios

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.debts.list.DebtsUiState
import app.moneta.feature.debts.logic.DebtGroupUi
import app.moneta.feature.debts.logic.DebtPersonMapper
import app.moneta.feature.debts.logic.DebtPersonUi
import app.moneta.feature.debts.logic.DebtRowUi
import app.moneta.feature.debts.logic.DebtsContent
import app.moneta.feature.debts.logic.DebtsMapper
import kotlinx.datetime.LocalDate

private const val OWED = "Мне должны"
private const val OWE = "Я должен"

/** A row of «Долги» on the iPhone. The heights are estimates at the usual text size. */
internal sealed interface IosDebtsItem : LinkedItem {
    data class Header(val title: String, val total: String?) : IosDebtsItem {
        override val key = title
        override val height = 51f
    }

    data class Person(
        override val key: String,
        val id: PayeeId,
        val name: String,
        val initial: String,
        val color: CategoryColor,
        val subtitle: String?,
        val amount: String?,
        val converted: String?,
        val place: RowPlace,
    ) : IosDebtsItem {
        override val height = 58f
    }

    data class Note(val text: String) : IosDebtsItem {
        override val key = "rates"
        override val height = 34f
    }

    data object Empty : IosDebtsItem {
        override val key = "empty"
        override val height = 380f
    }
}

private fun amount(money: Money) = formatAmount(money, AmountSign.None)

private fun approx(money: Money) = "≈\u00A0${formatAmount(money, AmountSign.None, wholeUnits = true)}"

/** [today] tells whether a date needs its year. */
internal fun iosDebts(state: DebtsUiState.Content, today: LocalDate): List<IosDebtsItem> = buildList {
    if (!state.hasDebts) {
        add(IosDebtsItem.Empty)
        return@buildList
    }
    val content = state.content
    group(OWED, content.owedToMe, today)
    group(OWE, content.iOwe, today)
    if (content.missingRates.isNotEmpty()) {
        add(IosDebtsItem.Note("Нет курса ${content.missingRates.joinToString(", ") { it.value }}: в итог не вошло"))
    }
    people("Рассчитались", null, content.settled, today)
}

private fun MutableList<IosDebtsItem>.group(title: String, group: DebtGroupUi, today: LocalDate) = people(title, amount(group.total), group.rows, today)

private fun MutableList<IosDebtsItem>.people(title: String, total: String?, rows: List<DebtRowUi>, today: LocalDate) {
    if (rows.isEmpty()) return
    add(IosDebtsItem.Header(title, total))
    rows.forEachIndexed { index, row ->
        add(
            IosDebtsItem.Person(
                // One person may owe in two currencies.
                key = "$title-${row.payeeId.value}-${row.amount?.currency?.value}",
                id = row.payeeId,
                name = row.name,
                initial = row.initial,
                color = row.color,
                // What was returned is in the history of the person.
                subtitle = row.since?.let { "с ${DebtsMapper.date(it, today)}" } ?: row.subtitle.ifEmpty { null },
                amount = row.amount?.let(::amount),
                converted = row.converted?.let(::approx),
                place = RowPlace.of(index, rows.size),
            ),
        )
    }
}

/** A row of the card of a person on the iPhone. */
internal sealed interface IosPersonItem : LinkedItem {
    data class Balance(val currency: CurrencyCode, val title: String, val amount: String, val converted: String?) : IosPersonItem {
        override val key = "balance-${currency.value}"
        override val height = if (converted == null) 82f else 102f
    }

    data class Settled(val amount: String, val note: String?) : IosPersonItem {
        override val key = "settled"
        override val height = 102f
    }

    /** The title of a button and the kind of the debt it opens. */
    data class Buttons(val kinds: List<Pair<String, String>>) : IosPersonItem {
        override val key = "buttons"
        override val height = 50f
    }

    data class Header(val title: String, val end: String) : IosPersonItem {
        override val key = title
        override val height = 51f
    }

    data class Operation(
        val id: OperationId,
        val title: String,
        val subtitle: String,
        val amount: String,
        val income: Boolean,
        /** What was still owed after it; with a minus and [iOwe] when the debt has turned over in the history. */
        val left: String,
        val iOwe: Boolean,
        val place: RowPlace,
    ) : IosPersonItem {
        override val key = "operation-${id.value}"
        override val height = 58f
    }
}

/** [everyone] — the list of the debts, which knows the rates. */
internal fun iosPerson(person: DebtPersonUi, everyone: DebtsContent?): List<IosPersonItem> = buildList {
    person.balances.forEach { balance ->
        val owed = balance.title == DebtPersonMapper.OWED_TITLE
        val rows = everyone?.let { if (owed) it.owedToMe.rows else it.iOwe.rows }.orEmpty()
        val converted = rows.firstOrNull { it.payeeId == person.payeeId && it.amount?.currency == balance.amount.currency }?.converted
        add(IosPersonItem.Balance(balance.amount.currency, if (owed) OWED else OWE, amount(balance.amount), converted?.let(::approx)))
    }
    if (person.settled) {
        val zero = Money(0, person.history.firstOrNull()?.amount?.currency ?: CurrencyCode("AMD"))
        add(IosPersonItem.Settled(amount(zero), person.settledNote?.replaceFirstChar { it.uppercase() }))
    }
    add(
        IosPersonItem.Buttons(
            listOfNotNull(
                "Дал" to DebtPersonMapper.KIND_GIVE,
                "Взял" to DebtPersonMapper.KIND_TAKE,
                if (person.settled) null else person.returnLabel to person.returnKind,
            ),
        ),
    )
    if (person.history.isEmpty()) return@buildList
    add(IosPersonItem.Header("История", "осталось"))
    val turned = person.history.any { it.saldoAfter.amountMinor < 0 } && person.history.any { it.saldoAfter.amountMinor > 0 }
    person.history.forEachIndexed { index, row ->
        val income = row.amountKind == AmountKind.Income
        add(
            IosPersonItem.Operation(
                id = row.operationId,
                title = row.title,
                subtitle = row.subtitle,
                amount = formatAmount(row.amount, if (income) AmountSign.Plus else AmountSign.Minus),
                income = income,
                left = formatAmount(row.saldoAfter, if (turned) AmountSign.Auto else AmountSign.None),
                iOwe = turned && row.saldoAfter.amountMinor < 0,
                place = RowPlace.of(index, person.history.size),
            ),
        )
    }
}
