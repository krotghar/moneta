package app.moneta.feature.categories.logic

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** What «за полгода» of a payee is counted with. */
class PayeeSpending(
    val today: LocalDate,
    private val main: CurrencyCode,
    private val currencies: Map<AccountId, CurrencyCode>,
    /** An amount of an operation in [main] by the rate of its date, `null` without one. */
    private val convert: (Money, LocalDate) -> Money?,
) {
    /** Expenses of [operations] in the last half year; those without a rate are left out. */
    fun of(operations: List<Operation>): Money? {
        val from = today.minus(DatePeriod(months = 6))
        return operations
            .filter { it.date > from && it.date <= today }
            .mapNotNull { operation ->
                val expense = operation.details as? OperationDetails.Expense ?: return@mapNotNull null
                val currency = currencies[expense.accountId] ?: return@mapNotNull null
                val amount = Money(expense.amountMinor, currency)
                if (currency == main) amount else convert(amount, operation.date)
            }
            .reduceOrNull(Money::plus)
    }
}
