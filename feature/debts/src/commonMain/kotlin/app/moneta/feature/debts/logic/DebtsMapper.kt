package app.moneta.feature.debts.logic

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.debt.DebtBalance
import app.moneta.core.model.debt.DebtLedger
import app.moneta.core.model.debt.DebtPerson
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate
import kotlin.math.abs

/**
 * One person on the list; [amount] is the saldo in its own currency without a sign, `null` for a settled person.
 * [subtitle] says since when and what was returned; [since] is its first part.
 */
data class DebtRowUi(
    val payeeId: PayeeId,
    val name: String,
    val initial: String,
    val color: CategoryColor,
    val subtitle: String,
    val amount: Money?,
    /** [amount] in the main currency when it is in another one and the rate is known. */
    val converted: Money? = null,
    val since: LocalDate? = null,
)

/** [total] is in the main currency over the rows whose rate is known. */
data class DebtGroupUi(val total: Money, val rows: List<DebtRowUi>)

data class DebtsContent(
    val owedToMe: DebtGroupUi,
    val iOwe: DebtGroupUi,
    val settled: List<DebtRowUi>,
    val missingRates: Set<CurrencyCode>,
)

/** The letter and the colour of a person's avatar: stable for the person. */
internal fun avatarInitial(name: String): String = name.trim().firstOrNull()?.uppercase() ?: "?"

internal fun avatarColor(id: PayeeId): CategoryColor = CategoryColor.entries[abs(id.value.hashCode() % CategoryColor.entries.size)]

internal fun money(minor: Long, currency: CurrencyCode): String = formatAmount(Money(abs(minor), currency), AmountSign.None)

object DebtsMapper {

    /**
     * The list of people: those who owe the user and those the user owes, a person with debts in two currencies has a
     * row in each. [toMain] converts a row amount to [main]; `null` — no rate, the row stays out of the totals.
     */
    fun content(
        people: List<DebtPerson>,
        operations: List<Operation>,
        accountCurrencies: Map<AccountId, CurrencyCode>,
        main: CurrencyCode,
        toMain: (Money) -> Money?,
        today: LocalDate,
    ): DebtsContent {
        val owed = mutableListOf<DebtRowUi>()
        val owe = mutableListOf<DebtRowUi>()
        val settled = mutableListOf<DebtRowUi>()
        var owedTotal = Money.zero(main)
        var oweTotal = Money.zero(main)
        val missing = linkedSetOf<CurrencyCode>()
        for (person in people) {
            if (person.settled) {
                settled += DebtRowUi(
                    person.payeeId, person.name, avatarInitial(person.name), avatarColor(person.payeeId),
                    if (person.lastDate > today) "запланирована на ${date(person.lastDate, today)}" else "последняя операция ${date(person.lastDate, today)}",
                    null,
                )
                continue
            }
            val history = DebtLedger.history(operations, accountCurrencies, person.payeeId)
            for (balance in person.balances.filter { it.saldoMinor != 0L }) {
                val amount = Money(abs(balance.saldoMinor), balance.currency)
                val converted = toMain(amount)
                val row = DebtRowUi(
                    person.payeeId, person.name, avatarInitial(person.name), avatarColor(person.payeeId),
                    subtitle(balance, history.cycleComment(balance), today), amount,
                    converted?.takeIf { balance.currency != main }, balance.since,
                )
                if (converted == null) missing += balance.currency
                if (balance.saldoMinor > 0) {
                    owed += row
                    if (converted != null) owedTotal += converted
                } else {
                    owe += row
                    if (converted != null) oweTotal += converted
                }
            }
        }
        return DebtsContent(DebtGroupUi(owedTotal, owed), DebtGroupUi(oweTotal, owe), settled, missing)
    }

    /** «с 12 октября · возвращено 30 000 ֏ из 80 000 ֏», «с 3 ноября · на ремонт», «с 25 ноября». */
    internal fun subtitle(balance: DebtBalance, comment: String?, today: LocalDate): String {
        val since = balance.since?.let { "с ${date(it, today)}" }.orEmpty()
        val tail = when {
            balance.returnedMinor > 0 ->
                "возвращено ${money(balance.returnedMinor, balance.currency)} из ${money(balance.lentMinor, balance.currency)}"
            !comment.isNullOrBlank() -> comment.trim()
            else -> null
        }
        return listOfNotNull(since.ifEmpty { null }, tail).joinToString(" · ")
    }

    private fun List<app.moneta.core.model.debt.DebtHistoryRow>.cycleComment(balance: DebtBalance): String? {
        val since = balance.since ?: return null
        return lastOrNull { it.currency == balance.currency && it.date >= since }?.comment
    }

    internal fun date(date: LocalDate, today: LocalDate): String {
        val day = RuDates.dayMonth(date)
        return if (date.year == today.year) day else "$day ${date.year}"
    }
}
