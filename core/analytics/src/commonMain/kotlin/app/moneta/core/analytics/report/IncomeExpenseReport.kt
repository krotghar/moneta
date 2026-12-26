package app.moneta.core.analytics.report

import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.FlowType
import app.moneta.core.analytics.PeriodClip
import app.moneta.core.analytics.clip
import app.moneta.core.analytics.monthsUntil
import app.moneta.core.analytics.plusMonths
import app.moneta.core.analytics.signedExpense
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth

/**
 * [savingsTransfers] is net: moved into savings minus brought back (may be negative); it is neither income nor expense.
 * [savings] = income - expense; [savingsRate] = savings / income, `null` when there is no income.
 */
data class IncomeExpense(
    val income: Money,
    val expense: Money,
    val savingsTransfers: Money,
    val savings: Money,
    val savingsRate: Double?,
)

data class IncomeExpenseMonth(val month: YearMonth, val through: LocalDate, val isPartial: Boolean, val values: IncomeExpense)

data class IncomeExpenseReport(
    val clip: PeriodClip,
    val totals: IncomeExpense,
    /** The window ending with the last month of the period; all months of a period that is longer than the window. */
    val months: List<IncomeExpenseMonth>,
    /** Total savings / total income over the full months of the window. */
    val averageSavingsRate: Double?,
    val firstMonth: YearMonth?,
)

private class Tot(var income: Long = 0, var expenseNet: Long = 0, var savingsOut: Long = 0, var savingsBack: Long = 0, var setAside: Long = 0)

private fun AnalyticsBook.totals(from: LocalDate, to: LocalDate): Tot {
    val tot = Tot()
    for (month in monthRange(from.yearMonth, to.yearMonth)) {
        val agg = byMonth[month] ?: continue
        if (from <= month.firstDay && to >= month.lastDay) {
            tot.income += agg.income
            tot.expenseNet += agg.expenseNet
            tot.savingsOut += agg.savingsOut
            tot.savingsBack += agg.savingsBack
            tot.setAside += agg.setAside
        } else {
            for (flow in agg.flows) {
                if (flow.date < from || flow.date > to) continue
                tot.expenseNet += flow.signedExpense()
                when {
                    flow.type == FlowType.SET_ASIDE -> tot.setAside += flow.amount.amountMinor
                    flow.isSavingsTransfer && flow.type == FlowType.EXPENSE -> tot.savingsOut += flow.amount.amountMinor
                    flow.isSavingsTransfer -> tot.savingsBack += flow.amount.amountMinor
                    flow.type == FlowType.INCOME -> tot.income += flow.amount.amountMinor
                }
            }
        }
    }
    return tot
}

private fun AnalyticsBook.values(tot: Tot): IncomeExpense {
    val expense = tot.expenseNet - tot.savingsOut
    val savings = tot.income - expense
    return IncomeExpense(
        income = money(tot.income),
        expense = money(expense),
        savingsTransfers = money(tot.savingsOut + tot.setAside - tot.savingsBack),
        savings = money(savings),
        savingsRate = if (tot.income > 0) savings.toDouble() / tot.income else null,
    )
}

fun AnalyticsBook.incomeExpense(period: AnalyticsPeriod, windowMonths: Int = 6): IncomeExpenseReport {
    val clip = period.clip(today)
    val inPeriod = period.from.yearMonth.monthsUntil(period.lastMonth) + 1
    val first = period.lastMonth.plusMonths(-(maxOf(windowMonths, inPeriod) - 1))
    val months = monthRange(first, period.lastMonth).map { month ->
        val through = minOf(month.lastDay, today)
        IncomeExpenseMonth(month, through, month.lastDay > today, values(totals(month.firstDay, through)))
    }
    val full = months.filter { !it.isPartial }
    val fullIncome = full.sumOf { it.values.income.amountMinor }
    val fullSavings = full.sumOf { it.values.savings.amountMinor }
    return IncomeExpenseReport(
        clip = clip,
        totals = values(totals(period.from, clip.through)),
        months = months,
        averageSavingsRate = if (fullIncome > 0) fullSavings.toDouble() / fullIncome else null,
        firstMonth = historyStart?.yearMonth,
    )
}
