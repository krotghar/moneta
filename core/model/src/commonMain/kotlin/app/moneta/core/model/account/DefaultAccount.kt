package app.moneta.core.model.account

import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** Which account a new operation starts from (6.10). */
object DefaultAccount {
    private const val RECENT_DAYS = 90
    private val byName = compareBy<Account>({ it.name.lowercase() }, { it.name })

    /** The [chosen] account if it is not archived, else the first budget account in the order of «Счета», else the first one. */
    private fun of(accounts: List<Account>, chosen: AccountId?): Account? {
        val active = accounts.filter { !it.archived }.sortedWith(byName)
        return active.firstOrNull { it.id == chosen }
            ?: active.firstOrNull { it.inBudget }
            ?: active.firstOrNull()
    }

    /**
     * The same, but while nothing is [chosen] the budget account with the most expenses of the last [RECENT_DAYS] days
     * goes first; of equal ones — the one spent from later.
     */
    fun of(accounts: List<Account>, chosen: AccountId?, operations: List<Operation>, today: LocalDate): Account? {
        val active = accounts.filter { !it.archived }
        if (active.any { it.id == chosen }) return of(accounts, chosen)
        val from = today.minus(DatePeriod(days = RECENT_DAYS))
        val expenseDates = operations
            .filter { it.date in from..today }
            .mapNotNull { operation -> (operation.details as? OperationDetails.Expense)?.let { it.accountId to operation.date } }
            .groupBy({ it.first }, { it.second })
        return active.filter { it.inBudget && it.id in expenseDates }.sortedWith(byName)
            .maxWithOrNull(compareBy({ expenseDates.getValue(it.id).size }, { expenseDates.getValue(it.id).max() }))
            ?: of(accounts, chosen)
    }
}
