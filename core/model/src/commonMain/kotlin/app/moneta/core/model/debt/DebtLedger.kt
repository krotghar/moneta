package app.moneta.core.model.debt

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate

/**
 * [saldoMinor] is positive when the person owes the user and negative when the user owes the person. [since] is the
 * date of the first operation of the current cycle (after the last time the saldo was zero); [lentMinor] and
 * [returnedMinor] are the cycle's movements towards the saldo sign and back.
 */
data class DebtBalance(
    val currency: CurrencyCode,
    val saldoMinor: Long,
    val since: LocalDate?,
    val lentMinor: Long,
    val returnedMinor: Long,
)

data class DebtPerson(
    val payeeId: PayeeId,
    val name: String,
    val balances: List<DebtBalance>,
    val lastDate: LocalDate,
) {
    val settled: Boolean get() = balances.all { it.saldoMinor == 0L }

    /**
     * The next return is the user's own. With debts both ways the oldest one decides: paying a debt back in another
     * currency opens a new debt the other way.
     */
    val userReturns: Boolean
        get() = balances.filter { it.saldoMinor != 0L }
            .minWithOrNull(compareBy({ it.since }, { it.saldoMinor < 0 }))
            .let { it != null && it.saldoMinor < 0 }
}

data class DebtHistoryRow(
    val operationId: OperationId,
    val date: LocalDate,
    val accountId: AccountId,
    val direction: DebtDirection,
    val amountMinor: Long,
    val currency: CurrencyCode,
    val saldoAfterMinor: Long,
    val comment: String?,
)

object DebtLedger {
    private val chronological = compareBy<Operation>({ it.date }, { it.meta.createdAt }, { it.id.value.toString() })

    /** People with at least one debt operation, the most recently active first. */
    fun people(
        operations: List<Operation>,
        accountCurrencies: Map<AccountId, CurrencyCode>,
        payees: List<Payee>,
        today: LocalDate,
    ): List<DebtPerson> {
        val names = payees.associate { it.id to it.name }
        return debts(operations, accountCurrencies)
            .groupBy { it.second.counterpartyId }
            .mapNotNull { (payeeId, items) ->
                val name = names[payeeId] ?: return@mapNotNull null
                val sorted = items.sortedWith(compareBy(chronological) { it.first })
                val balances = sorted.groupBy { it.third }.map { (currency, byCurrency) ->
                    balance(currency, byCurrency.filter { it.first.date <= today }.map { it.first.date to it.second })
                }.sortedBy { it.currency.value }
                DebtPerson(payeeId, name, balances, sorted.maxOf { it.first.date })
            }
            .sortedWith(compareByDescending<DebtPerson> { it.lastDate }.thenBy { it.name })
    }

    /** History of one person, newest first, with the saldo in the operation currency after each row. */
    fun history(
        operations: List<Operation>,
        accountCurrencies: Map<AccountId, CurrencyCode>,
        payeeId: PayeeId,
    ): List<DebtHistoryRow> {
        val running = mutableMapOf<CurrencyCode, Long>()
        return debts(operations, accountCurrencies)
            .filter { it.second.counterpartyId == payeeId }
            .sortedWith(compareBy(chronological) { it.first })
            .map { (operation, debt, currency) ->
                val saldo = running.getOrElse(currency) { 0L } + signed(debt)
                running[currency] = saldo
                DebtHistoryRow(
                    operation.id, operation.date, debt.accountId, debt.direction, debt.amountMinor, currency,
                    saldo, operation.comment,
                )
            }
            .reversed()
    }

    private fun debts(operations: List<Operation>, accountCurrencies: Map<AccountId, CurrencyCode>) =
        operations.mapNotNull { operation ->
            val debt = operation.details as? OperationDetails.Debt ?: return@mapNotNull null
            val currency = accountCurrencies[debt.accountId] ?: return@mapNotNull null
            Triple(operation, debt, currency)
        }

    private fun signed(debt: OperationDetails.Debt): Long =
        if (debt.direction == DebtDirection.GIVEN) debt.amountMinor else -debt.amountMinor

    private fun balance(
        currency: CurrencyCode,
        counted: List<Pair<LocalDate, OperationDetails.Debt>>,
    ): DebtBalance {
        var saldo = 0L
        var since: LocalDate? = null
        var given = 0L
        var received = 0L
        for ((date, debt) in counted) {
            if (since == null) since = date
            if (debt.direction == DebtDirection.GIVEN) given += debt.amountMinor else received += debt.amountMinor
            val before = saldo
            saldo += signed(debt)
            if (saldo == 0L) {
                since = null
                given = 0
                received = 0
            } else if (before != 0L && (before > 0) != (saldo > 0)) {
                since = date
                given = if (saldo > 0) saldo else 0
                received = if (saldo < 0) -saldo else 0
            }
        }
        return when {
            saldo > 0 -> DebtBalance(currency, saldo, since, given, received)
            saldo < 0 -> DebtBalance(currency, saldo, since, received, given)
            else -> DebtBalance(currency, 0, null, 0, 0)
        }
    }
}
