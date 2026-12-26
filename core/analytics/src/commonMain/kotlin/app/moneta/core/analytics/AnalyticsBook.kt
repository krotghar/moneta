package app.moneta.core.analytics

import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.tag.TagId
import app.moneta.core.analytics.internal.BalanceHistory
import app.moneta.core.analytics.internal.FlowExtractor
import app.moneta.core.analytics.internal.MainConverter
import app.moneta.core.analytics.internal.RecurringDetector
import app.moneta.core.analytics.report.RecurringPattern
import app.moneta.core.budget.BudgetCalculator
import app.moneta.core.budget.BudgetInput
import app.moneta.core.budget.BudgetLedger
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth

/** Per-month aggregates, built in the same pass as the flows. Amounts are minor units of the main currency. */
internal class MonthAgg(val month: YearMonth) {
    /** Net expense by envelope: expenses minus refunds. */
    val expenseByCategory = HashMap<CategoryId, Long>()
    val expenseByTop = HashMap<CategoryId, Long>()
    /** Number of EXPENSE flows (refunds reduce the sum, not the count). */
    val expenseCountByCategory = HashMap<CategoryId, Int>()
    /** INCOME flows that are not money brought back from savings. */
    var income = 0L
    /** Moved into savings (expense flows marked as savings transfers) and brought back from it. */
    var savingsOut = 0L
    var savingsBack = 0L
    /** Moved into savings straight from free money: in no expense figure. */
    var setAside = 0L
    /** Net expense of the month: expenses minus refunds, savings transfers included. */
    var expenseNet = 0L
    /** Moved into savings minus brought back; negative when more came back. */
    val savingsNet: Long get() = savingsOut + setAside - savingsBack
    /** Net expense by day of month, index = day - 1. */
    val dailyExpense = LongArray(month.lastDay.day)
    val flows = ArrayList<AnalyticsFlow>()
}

/**
 * All figures of the "Analytics" tab come from one pass over the operations: [build] classifies them into [flows]
 * and per-month aggregates, reports are pure functions of the book and a period.
 */
class AnalyticsBook internal constructor(
    internal val input: AnalyticsInput,
    val flows: List<AnalyticsFlow>,
    val warnings: List<AnalyticsWarning>,
    /** Every active recurring pattern found, hidden ones included. */
    internal val patterns: List<RecurringPattern> = emptyList(),
) {
    val mainCurrency: CurrencyCode get() = input.mainCurrency
    val today: LocalDate get() = input.today

    /** The date of the first budget operation. */
    val historyStart: LocalDate? = flows.firstOrNull()?.date

    /** Ended months from the month of the first budget operation up to the month before the current one. */
    val fullMonthsOfHistory: Int =
        historyStart?.let { maxOf(0, it.yearMonth.monthsUntil(input.today.yearMonth)) } ?: 0

    /** No operations at all (not only none in the budget). */
    val isEmpty: Boolean get() = input.operations.isEmpty()

    internal val parentOf: Map<CategoryId, CategoryId?> = input.categories.associate { it.id to it.parentId }
    internal val byMonth: Map<YearMonth, MonthAgg>

    init {
        val months = HashMap<YearMonth, MonthAgg>()
        for (flow in flows) {
            val agg = months.getOrPut(flow.date.yearMonth) { MonthAgg(flow.date.yearMonth) }
            agg.flows += flow
            val signed = flow.signedExpense()
            if (flow.isEnvelopeFlow) {
                agg.expenseByCategory.merge(flow.categoryId, signed, Long::plus)
                agg.expenseByTop.merge(flow.topCategoryId, signed, Long::plus)
                agg.dailyExpense[flow.date.day - 1] += signed
                agg.expenseNet += signed
            }
            if (flow.type == FlowType.EXPENSE) agg.expenseCountByCategory.merge(flow.categoryId, 1, Int::plus)
            when {
                flow.type == FlowType.SET_ASIDE -> agg.setAside += flow.amount.amountMinor
                flow.isSavingsTransfer && flow.type == FlowType.EXPENSE -> agg.savingsOut += flow.amount.amountMinor
                flow.isSavingsTransfer -> agg.savingsBack += flow.amount.amountMinor
                flow.type == FlowType.INCOME -> agg.income += flow.amount.amountMinor
            }
        }
        byMonth = months
    }

    /**
     * Net expense (expenses minus refunds) of [from]..[to] by top-level category (or by envelope with [byTop] = false).
     * Whole months come from the aggregates, the edges and tag filters from the flows of the month.
     */
    internal fun spend(from: LocalDate, to: LocalDate, tagId: TagId?, byTop: Boolean = true): Map<CategoryId, Long> {
        val result = HashMap<CategoryId, Long>()
        var month = from.yearMonth
        val last = to.yearMonth
        while (month <= last) {
            val agg = byMonth[month]
            if (agg != null) {
                if (tagId == null && from <= month.firstDay && to >= month.lastDay) {
                    (if (byTop) agg.expenseByTop else agg.expenseByCategory).forEach { (id, sum) ->
                        result.merge(id, sum, Long::plus)
                    }
                } else {
                    for (flow in agg.flows) {
                        if (flow.date < from || flow.date > to || !flow.isEnvelopeFlow) continue
                        if (tagId != null && tagId !in flow.tagIds) continue
                        result.merge(if (byTop) flow.topCategoryId else flow.categoryId, flow.signedExpense(), Long::plus)
                    }
                }
            }
            month = month.plusMonths(1)
        }
        return result
    }

    internal val converter = MainConverter(input.mainCurrency, input.rates)

    /** Balance history of every account by operation date (all accounts, the budget flag does not matter). */
    internal val balances: Map<AccountId, BalanceHistory>

    /** Money lent minus money borrowed, by the account the debt operation went through. */
    internal val debts: Map<AccountId, BalanceHistory>

    init {
        val balanceDeltas = HashMap<AccountId, MutableList<Pair<Long, Long>>>()
        val debtDeltas = HashMap<AccountId, MutableList<Pair<Long, Long>>>()
        val known = input.accounts.map { it.id }.toSet()
        fun add(target: MutableMap<AccountId, MutableList<Pair<Long, Long>>>, id: AccountId, date: LocalDate, delta: Long) {
            if (id in known) target.getOrPut(id) { ArrayList() } += date.toEpochDays() to delta
        }
        for (operation in input.operations) {
            if (operation.date > input.today) continue
            when (val details = operation.details) {
                is OperationDetails.Expense -> add(balanceDeltas, details.accountId, operation.date, -details.amountMinor)
                is OperationDetails.Income -> add(balanceDeltas, details.accountId, operation.date, details.amountMinor)
                is OperationDetails.Debt -> {
                    val given = details.direction == DebtDirection.GIVEN
                    add(balanceDeltas, details.accountId, operation.date, if (given) -details.amountMinor else details.amountMinor)
                    add(debtDeltas, details.accountId, operation.date, if (given) details.amountMinor else -details.amountMinor)
                }
                is OperationDetails.Transfer -> {
                    add(balanceDeltas, details.fromAccountId, operation.date, -details.fromAmountMinor)
                    add(balanceDeltas, details.toAccountId, operation.date, details.toAmountMinor)
                }
            }
        }
        balances = balanceDeltas.mapValues { BalanceHistory.of(it.value) }
        debts = debtDeltas.mapValues { BalanceHistory.of(it.value) }
    }

    /** The balance of [account] at the end of [date] in its own currency; the start balance counts from its start date. */
    internal fun balanceOf(account: Account, date: LocalDate): Long =
        (if (account.startDate <= date) account.startBalance.amountMinor else 0L) + (balances[account.id]?.at(date) ?: 0L)

    internal fun debtOf(account: Account, date: LocalDate): Long = debts[account.id]?.at(date) ?: 0L

    private fun budgetInput(start: YearMonth) = BudgetInput(
        input.mainCurrency, start, input.accounts, input.categories, input.operations, input.allocations,
        input.rates, input.today,
    )

    /** Calculated once, on first use (thread-safe), through the current month. */
    private val currentLedger: BudgetLedger? by lazy {
        input.budgetStartMonth?.let { BudgetCalculator.calculate(budgetInput(it), input.today.yearMonth) }
    }

    /** The budget calculated through [through] (or later); `null` when the budget has no start month. */
    internal fun ledger(through: YearMonth): BudgetLedger? {
        val start = input.budgetStartMonth ?: return null
        return if (through <= input.today.yearMonth) currentLedger else BudgetCalculator.calculate(budgetInput(start), through)
    }

    /** True when [id] is [ancestor] or lies below it in the category tree. */
    internal fun isWithin(id: CategoryId, ancestor: CategoryId): Boolean {
        var current: CategoryId? = id
        var guard = 0
        while (current != null && guard++ < 16) {
            if (current == ancestor) return true
            current = parentOf[current]
        }
        return false
    }

    companion object {
        fun build(input: AnalyticsInput): AnalyticsBook {
            val extracted = FlowExtractor.extract(input)
            val patterns = RecurringDetector.detect(input, extracted.flows, MainConverter(input.mainCurrency, input.rates))
            val detected = patterns.filter { it.key !in input.hiddenPatterns }
                .flatMap { pattern -> pattern.occurrences.map { it.operationId } }.toHashSet()
            val marked = extracted.flows.map {
                if (it.recurring == null && it.operationId in detected) it.copy(recurring = RecurringMark.DETECTED) else it
            }
            return AnalyticsBook(input, marked, extracted.warnings, patterns)
        }
    }
}
