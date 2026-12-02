package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.plusMonths
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth

/**
 * "Reserve in months": savings on the off-budget accounts that count in savings / the average monthly expense over the
 * six full months before [month] (without transfers into savings). Fewer months of history — [isRough];
 * no full months or no spending — [months] is `null`.
 */
data class ReservePoint(
    val month: YearMonth,
    val date: LocalDate,
    val savings: Money,
    val averageExpense: Money?,
    val months: Double?,
    val monthsUsed: Int,
    val isRough: Boolean,
)

/** [balance] is in the account currency, [amount] in the main one (`null` without a rate). */
data class SavingsAccount(val accountId: AccountId, val countInSavings: Boolean, val balance: Money, val amount: Money?)

data class ReserveReport(
    val current: ReservePoint,
    /** Months of reserve now minus a month ago; `null` when either is unknown. */
    val changeMonth: Double?,
    val changeYear: Double?,
    val points: List<ReservePoint>,
    val accounts: List<SavingsAccount>,
)

private const val EXPENSE_MONTHS = 6

private fun AnalyticsBook.reservePoint(month: YearMonth, asOf: LocalDate): ReservePoint {
    val savings = input.accounts.filter { !it.inBudget && it.countInSavings }.sumOf { account ->
        val balance = balanceOf(account, asOf)
        if (balance == 0L) 0L else converter.convert(Money(balance, account.currency), asOf)?.amountMinor ?: 0L
    }
    val first = historyStart?.yearMonth
    val used = monthRange(month.plusMonths(-EXPENSE_MONTHS), month.plusMonths(-1)).filter { first != null && it >= first }
    val expense = used.sumOf { (byMonth[it]?.expenseNet ?: 0L) - (byMonth[it]?.savingsOut ?: 0L) }
    val average = if (used.isEmpty()) null else roundDiv(expense, used.size)
    return ReservePoint(
        month = month,
        date = asOf,
        savings = money(savings),
        averageExpense = average?.let { money(it) },
        months = if (average != null && average > 0) savings.toDouble() / average else null,
        monthsUsed = used.size,
        isRough = used.size < EXPENSE_MONTHS,
    )
}

fun AnalyticsBook.reserve(period: AnalyticsPeriod, months: Int = 12): ReserveReport {
    val asOf = minOf(period.to, today)
    val lastMonth = minOf(period.lastMonth, today.yearMonth)
    fun pointOf(month: YearMonth) = reservePoint(month, if (month == lastMonth) asOf else month.lastDay)
    val points = monthRange(lastMonth.plusMonths(-(months - 1)), lastMonth).map(::pointOf)
    val current = points.last()
    fun change(back: Int): Double? {
        val before = pointOf(lastMonth.plusMonths(-back)).months
        val now = current.months
        return if (before != null && now != null) now - before else null
    }
    val accounts = input.accounts.filter { !it.inBudget }.mapNotNull { account ->
        val balance = balanceOf(account, asOf)
        if (account.archived && balance == 0L) return@mapNotNull null
        SavingsAccount(
            account.id, account.countInSavings, Money(balance, account.currency),
            converter.convert(Money(balance, account.currency), asOf),
        )
    }
    return ReserveReport(current, change(1), change(12), points, accounts)
}
