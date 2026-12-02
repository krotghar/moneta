package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.AnalyticsWarning
import app.moneytracker.core.analytics.plusMonths
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth

/**
 * Capital = balances of all accounts (loans are negative) + money lent minus money borrowed, in the main currency.
 * Accounts without a rate to the main currency are left out and listed in [warnings].
 */
data class CapitalReport(
    val asOf: LocalDate,
    val total: Money,
    val changeSinceMonthStart: Money,
    /** From the end of the month before the first point to the last point. */
    val changeOverWindow: Money,
    val points: List<CapitalPoint>,
    val composition: CapitalComposition,
    val warnings: List<AnalyticsWarning>,
)

/** [date] is the end of [month], or the report date for the current month; [change] is against the previous point. */
data class CapitalPoint(val month: YearMonth, val date: LocalDate, val total: Money, val change: Money)

data class CapitalComposition(
    val budgetAccounts: BudgetAccountsPart,
    val offBudget: List<AccountPart>,
    /** Money lent minus money borrowed. */
    val debts: Money,
    val loans: List<AccountPart>,
)

data class BudgetAccountsPart(val count: Int, val amount: Money)

/** [balance] is in the account currency, [amount] in the main one. */
data class AccountPart(val accountId: AccountId, val balance: Money, val amount: Money)

private class Snapshot(
    val total: Long,
    val budgetCount: Int,
    val budgetAmount: Long,
    val offBudget: List<AccountPart>,
    val debts: Long,
    val loans: List<AccountPart>,
    val warnings: List<AnalyticsWarning>,
)

private fun AnalyticsBook.snapshot(date: LocalDate): Snapshot {
    var budgetCount = 0
    var budgetAmount = 0L
    var debts = 0L
    val offBudget = ArrayList<AccountPart>()
    val loans = ArrayList<AccountPart>()
    val warnings = ArrayList<AnalyticsWarning>()
    for (account in input.accounts) {
        val balance = balanceOf(account, date)
        val owed = debtOf(account, date)
        if (account.inBudget && account.type != AccountType.LOAN && (!account.archived || balance != 0L)) budgetCount++
        if (balance == 0L && owed == 0L) continue
        if (balance != 0L) {
            val own = Money(balance, account.currency)
            val converted = converter.convert(own, date)
            if (converted == null) {
                warnings += AnalyticsWarning.MissingBalanceRate(account.id, date, account.currency)
            } else if (account.type == AccountType.LOAN) {
                loans += AccountPart(account.id, own, converted)
            } else if (account.inBudget) {
                budgetAmount += converted.amountMinor
            } else {
                offBudget += AccountPart(account.id, own, converted)
            }
        }
        if (owed != 0L) {
            val converted = converter.convert(Money(owed, account.currency), date)
            if (converted == null) {
                warnings += AnalyticsWarning.MissingBalanceRate(account.id, date, account.currency)
            } else {
                debts += converted.amountMinor
            }
        }
    }
    val total = budgetAmount + debts + offBudget.sumOf { it.amount.amountMinor } + loans.sumOf { it.amount.amountMinor }
    return Snapshot(total, budgetCount, budgetAmount, offBudget, debts, loans, warnings)
}

fun AnalyticsBook.capital(period: AnalyticsPeriod, months: Int = 12): CapitalReport {
    val asOf = minOf(period.to, today)
    val lastMonth = minOf(period.lastMonth, today.yearMonth)
    val monthList = monthRange(lastMonth.plusMonths(-(months - 1)), lastMonth)
    val dateOf = { month: YearMonth -> if (month == today.yearMonth || month.lastDay > asOf) asOf else month.lastDay }
    val before = snapshot(monthList.first().plusMonths(-1).lastDay)
    val warnings = LinkedHashSet<AnalyticsWarning>()
    var previous = before.total
    val points = monthList.map { month ->
        val snap = snapshot(dateOf(month))
        warnings += snap.warnings
        CapitalPoint(month, dateOf(month), money(snap.total), money(snap.total - previous)).also { previous = snap.total }
    }
    val current = snapshot(asOf)
    warnings += current.warnings
    val monthStart = snapshot(asOf.yearMonth.plusMonths(-1).lastDay)
    return CapitalReport(
        asOf = asOf,
        total = money(current.total),
        changeSinceMonthStart = money(current.total - monthStart.total),
        changeOverWindow = money(points.last().total.amountMinor - before.total),
        points = points,
        composition = CapitalComposition(
            budgetAccounts = BudgetAccountsPart(current.budgetCount, money(current.budgetAmount)),
            offBudget = current.offBudget,
            debts = money(current.debts),
            loans = current.loans,
        ),
        warnings = warnings.toList(),
    )
}
