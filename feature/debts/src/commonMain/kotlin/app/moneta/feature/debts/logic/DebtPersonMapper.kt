package app.moneta.feature.debts.logic

import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.debt.DebtBalance
import app.moneta.core.model.debt.DebtHistoryRow
import app.moneta.core.model.debt.DebtPerson
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate

/** The saldo of one currency on the card: [title] says who owes, [details] — what was given and returned. */
data class DebtBalanceUi(val title: String, val amount: Money, val details: String?, val owedToMe: Boolean = false)

data class DebtHistoryRowUi(
    val operationId: OperationId,
    val title: String,
    val subtitle: String,
    val avatar: OperationAvatar,
    val amount: Money,
    val amountKind: AmountKind,
    /** The saldo after the operation, signed: «сальдо 50 000 ֏». */
    val saldoAfter: Money,
)

data class DebtPersonUi(
    val payeeId: PayeeId,
    val name: String,
    val initial: String,
    val color: CategoryColor,
    val settled: Boolean,
    /** Every currency of the person with a non-zero saldo; for a settled person — «Никто никому не должен». */
    val balances: List<DebtBalanceUi>,
    val settledTitle: String,
    val settledNote: String?,
    /** «Вернули», or «Вернул» while the user owes. */
    val returnLabel: String,
    /** Names of `DebtEntryKind`: the third button, and the menu item «Новая операция» (a return while the debt is open). */
    val returnKind: String,
    val defaultKind: String,
    val history: List<DebtHistoryRowUi>,
)

object DebtPersonMapper {
    const val SETTLED_TITLE = "Никто никому не должен"
    const val OWED_TITLE = Words.OWED_TO_ME
    const val OWE_TITLE = Words.I_OWE
    const val KIND_GIVE = "GIVE"
    const val KIND_TAKE = "TAKE"
    const val KIND_RETURN = "RETURN"

    fun ui(person: DebtPerson, history: List<DebtHistoryRow>, accountNames: Map<AccountId, String>, today: LocalDate): DebtPersonUi {
        val open = person.balances.filter { it.saldoMinor != 0L }
        val lastReturn = history.firstOrNull { it.saldoAfterMinor == 0L }?.date
        return DebtPersonUi(
            payeeId = person.payeeId,
            name = person.name,
            initial = avatarInitial(person.name),
            color = avatarColor(person.payeeId),
            settled = person.settled,
            balances = open.map(::balance),
            settledTitle = SETTLED_TITLE,
            settledNote = lastReturn?.takeIf { person.settled }?.let { "последний возврат — ${DebtsMapper.date(it, today)}" },
            returnLabel = if (person.userReturns) "Вернул" else "Вернули",
            returnKind = KIND_RETURN,
            defaultKind = if (person.settled) KIND_GIVE else KIND_RETURN,
            history = rows(history, accountNames, today),
        )
    }

    private fun balance(balance: DebtBalance): DebtBalanceUi {
        val owedToUser = balance.saldoMinor > 0
        val details = if (balance.lentMinor == 0L && balance.returnedMinor == 0L) {
            null
        } else {
            val given = (if (owedToUser) "выдано " else "взято ") + money(balance.lentMinor, balance.currency)
            if (balance.returnedMinor > 0) "$given · возвращено ${money(balance.returnedMinor, balance.currency)}" else given
        }
        return DebtBalanceUi(
            title = if (owedToUser) OWED_TITLE else OWE_TITLE,
            amount = Money(kotlin.math.abs(balance.saldoMinor), balance.currency),
            details = details,
            owedToMe = owedToUser,
        )
    }

    private fun rows(history: List<DebtHistoryRow>, accountNames: Map<AccountId, String>, today: LocalDate): List<DebtHistoryRowUi> =
        history.map { row ->
            val before = row.saldoAfterMinor - if (row.direction == DebtDirection.GIVEN) row.amountMinor else -row.amountMinor
            val given = row.direction == DebtDirection.GIVEN
            val isReturn = if (given) before < 0 else before > 0
            val title = when {
                isReturn && given -> "Вернул долг"
                isReturn -> "Вернули долг"
                given -> "Дал в долг"
                else -> "Взял в долг"
            }
            val icon = when {
                isReturn -> "undo"
                given -> "call_made"
                else -> "call_received"
            }
            val subtitle = listOfNotNull(
                RuDates.dayMonthShort(row.date, today) + " · " + accountNames[row.accountId].orEmpty(),
                row.comment?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            DebtHistoryRowUi(
                operationId = row.operationId,
                title = title,
                subtitle = subtitle,
                avatar = OperationAvatar.Category(icon, CategoryColor.Graphite),
                amount = Money(row.amountMinor, row.currency),
                amountKind = if (given) AmountKind.Expense else AmountKind.Income,
                saldoAfter = Money(row.saldoAfterMinor, row.currency),
            )
        }
}
