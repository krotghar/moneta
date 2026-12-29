package app.moneta.core.budget

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.budget.BudgetAllocation
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyConverter
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth
import kotlinx.datetime.plusMonth
import kotlinx.datetime.yearMonth

data class BudgetInput(
    val mainCurrency: CurrencyCode,
    val startMonth: YearMonth,
    val accounts: List<Account>,
    val categories: List<Category>,
    val operations: List<Operation>,
    val allocations: List<BudgetAllocation>,
    val rates: RateTable,
    /** Operations dated after it are planned and count nowhere until their date. */
    val today: LocalDate,
)

/**
 * Envelope budget (P5, R9) computed from the user's input only; nothing is stored.
 *
 * For every month M from the start month:
 * - envelope: available = carryover + allocated + activity, carryover = max(0, available of M-1);
 *   a negative available of M-1 is taken from the free money of M instead;
 * - free (cumulative) = free of M-1 + inflows of M - allocations to M + overspending of M-1;
 *   the shown free money also subtracts allocations to months after M.
 *
 * Group coverage: a category with subcategories keeps its own money as the group's own envelope ("Общий"). After the
 * raw available of the month is known, a positive own envelope covers the negative available of its subcategories
 * (by calculation, no records), the one that went negative earlier first, then by name. Neighbours' plus is never
 * touched and an own envelope that is empty or negative covers nothing. Only the uncovered remainder goes to free
 * money of the next month; carryover is taken from the covered remainders. The tree is the current one, archived
 * subcategories included; months before the start are not covered.
 *
 * Inflows are incomes, received debts and transfers from tracking accounts to budget accounts.
 * An income with an expense category is a refund (P8): it goes to that envelope, not to free money;
 * a category of kind "both" counts as an income category for incomes.
 * Outflows (envelope activity) are expenses, given debts and transfers from budget accounts to
 * tracking accounts; a given debt goes to the envelope it was given from. Anything without a category goes to
 * [CategoryId.UNCATEGORIZED], except a transfer to an account that is not a loan: it is taken straight from the free
 * money of its month ([takesTransferFromFreeMoney]).
 * Transfers between
 * budget accounts are ignored. The `inBudget` flag has no history (P7). Operations dated after [BudgetInput.today]
 * are left out.
 */
object BudgetCalculator {

    fun calculate(input: BudgetInput, through: YearMonth): BudgetLedger {
        val start = input.startMonth
        val startDay = start.firstDay
        val converter = Converter(input.mainCurrency, input.rates)
        val accounts = input.accounts.associateBy { it.id }
        val buckets = HashMap<YearMonth, MonthBucket>()
        fun bucket(month: YearMonth) = buckets.getOrPut(month) { MonthBucket() }

        val openingMinor = LinkedHashMap<AccountId, Long>()
        input.accounts.filter { it.inBudget }.forEach { account ->
            if (account.startDate < startDay) {
                openingMinor[account.id] = account.startBalance.amountMinor
            } else if (!account.startBalance.isZero) {
                val target = bucket(account.startDate.yearMonth)
                val converted = converter.convert(account.startBalance, account.startDate)
                if (converted == null) {
                    target.warnings += BudgetWarning.MissingRateForBalance(
                        account.id, account.startDate, account.currency,
                    )
                } else {
                    target.inflow += BreakdownLine.AccountStartBalanceLine(
                        account.id, account.startDate, account.startBalance, converted.rate, converted.money,
                    )
                }
            }
        }

        fun isBudget(id: AccountId) = accounts[id]?.inBudget == true
        fun currencyOf(id: AccountId) = accounts.getValue(id).currency
        fun adjustOpening(operation: Operation, id: AccountId, delta: Long) {
            if (operation.date < startDay && isBudget(id)) {
                openingMinor[id] = addExact(openingMinor[id] ?: 0L, delta)
            }
        }
        fun record(
            operation: Operation,
            accountId: AccountId,
            amountMinor: Long,
            categoryId: CategoryId?,
            outflow: Boolean,
            mainAmountMinor: Long?,
            toEnvelope: Boolean = outflow,
        ) {
            val target = bucket(operation.date.yearMonth)
            val original = Money(amountMinor, currencyOf(accountId))
            val converted = if (mainAmountMinor != null) {
                Conversion(Money(mainAmountMinor, input.mainCurrency), null)
            } else {
                converter.convert(original, operation.date)
            }
            if (converted == null) {
                target.warnings += BudgetWarning.MissingRateForOperation(operation.id, operation.date, original.currency)
                return
            }
            val line = BreakdownLine.OperationLine(
                operationId = operation.id,
                date = operation.date,
                kind = operation.details.kind,
                accountId = accountId,
                categoryId = categoryId,
                original = original,
                rate = converted.rate,
                amount = if (outflow) -converted.money else converted.money,
                fromSavings = !outflow && (operation.details as? OperationDetails.Transfer)?.let { accounts[it.fromAccountId]?.type != AccountType.LOAN } == true,
            )
            if (toEnvelope) {
                target.activity.getOrPut(categoryId ?: CategoryId.UNCATEGORIZED) { mutableListOf() } += line
            } else {
                // Negative for a transfer taken from free money.
                target.inflow += line
            }
        }
        val expenseCategories = input.categories.filter { it.kind == CategoryKind.EXPENSE }.map { it.id }.toSet()
        val flows = BudgetFlowRules(input.accounts, input.mainCurrency, expenseCategories)

        for (operation in input.operations) {
            if (operation.date > input.today) continue
            when (val details = operation.details) {
                is OperationDetails.Expense -> adjustOpening(operation, details.accountId, -details.amountMinor)
                is OperationDetails.Income -> adjustOpening(operation, details.accountId, details.amountMinor)
                is OperationDetails.Debt -> {
                    val given = details.direction == DebtDirection.GIVEN
                    adjustOpening(operation, details.accountId, if (given) -details.amountMinor else details.amountMinor)
                }
                is OperationDetails.Transfer -> {
                    adjustOpening(operation, details.fromAccountId, -details.fromAmountMinor)
                    adjustOpening(operation, details.toAccountId, details.toAmountMinor)
                }
            }
            flows.outflowOf(operation.details)?.let {
                record(operation, it.accountId, it.amountMinor, it.categoryId, true, it.mainAmountMinor, toEnvelope = !it.fromFree)
            }
            flows.inflowOf(operation.details)?.let {
                record(operation, it.accountId, it.amountMinor, it.categoryId, false, it.mainAmountMinor)
            }
            flows.refundOf(operation.details)?.let {
                record(operation, it.accountId, it.amountMinor, it.categoryId, false, it.mainAmountMinor, toEnvelope = true)
            }
        }

        val openingLines = mutableListOf<BreakdownLine>()
        openingMinor.forEach { (accountId, amountMinor) ->
            if (amountMinor == 0L) return@forEach
            val original = Money(amountMinor, currencyOf(accountId))
            val converted = converter.convert(original, startDay)
            if (converted == null) {
                bucket(start).warnings += BudgetWarning.MissingRateForBalance(accountId, startDay, original.currency)
            } else {
                openingLines += BreakdownLine.OpeningBalanceLine(
                    accountId, startDay, original, converted.rate, converted.money,
                )
            }
        }

        val allocations = HashMap<YearMonth, LinkedHashMap<CategoryId, Long>>()
        for (allocation in input.allocations) {
            if (allocation.amount.isZero) continue
            val converted = converter.convert(allocation.amount, allocation.month.firstDay)
            if (converted == null) {
                bucket(allocation.month).warnings += BudgetWarning.MissingRateForAllocation(
                    allocation.categoryId, allocation.month, allocation.amount.currency,
                )
                continue
            }
            val byCategory = allocations.getOrPut(allocation.month) { LinkedHashMap() }
            byCategory[allocation.categoryId] = addExact(
                byCategory[allocation.categoryId] ?: 0L, converted.money.amountMinor,
            )
        }

        val last = maxOf(through, start)
        val active = HashMap<YearMonth, ActiveMonthData>()
        val main = input.mainCurrency
        val children: Map<CategoryId, List<Category>> = input.categories
            .filter { it.parentId != null }
            .groupBy { it.parentId!! }
        var previousAvailable: Map<CategoryId, Long> = emptyMap()
        var previousFree = 0L
        var month = start
        while (month <= last) {
            val current = buckets[month] ?: MonthBucket()
            val monthAllocations = allocations[month].orEmpty()
            val categories = LinkedHashSet<CategoryId>().apply {
                previousAvailable.filterValues { it != 0L }.keys.forEach(::add)
                addAll(monthAllocations.keys)
                addAll(current.activity.keys)
            }
            val envelopes = LinkedHashMap<CategoryId, EnvelopeData>()
            val available = LinkedHashMap<CategoryId, Long>()
            for (categoryId in categories) {
                val carry = previousAvailable[categoryId]?.coerceAtLeast(0L) ?: 0L
                val carryLines = if (carry != 0L) {
                    listOf(BreakdownLine.CarryoverLine(categoryId, month.minusMonth(), Money(carry, main)))
                } else {
                    emptyList()
                }
                val allocated = monthAllocations[categoryId] ?: 0L
                val allocationLines = if (allocated != 0L) {
                    listOf(BreakdownLine.AllocationLine(categoryId, month, Money(allocated, main)))
                } else {
                    emptyList()
                }
                val activityLines = current.activity[categoryId].orEmpty()
                val data = EnvelopeData(carryLines, allocationLines, activityLines)
                envelopes[categoryId] = data
                available[categoryId] = data.available(main)
            }

            for ((parentId, kids) in children) {
                if (parentId !in envelopes) continue
                val members = kids.filter { it.id in envelopes }.map { kid ->
                    val data = envelopes.getValue(kid.id)
                    val opening = Figure.of(main, data.carryover + data.allocated).total.amountMinor
                    CoverageMember(
                        kid.id, kid.name, available.getValue(kid.id),
                        GroupCoverage.wentNegative(month, opening, data.activity),
                    )
                }
                val lines = GroupCoverage.cover(month, parentId, available.getValue(parentId), members, main)
                for ((categoryId, coverage) in lines) {
                    val data = envelopes.getValue(categoryId).let { it.copy(coverage = it.coverage + coverage) }
                    envelopes[categoryId] = data
                    available[categoryId] = data.available(main)
                }
            }

            val freeLines = mutableListOf<BreakdownLine>()
            if (month == start) {
                freeLines += openingLines
            } else if (previousFree != 0L) {
                freeLines += BreakdownLine.PreviousFreeLine(month.minusMonth(), Money(previousFree, main))
            }
            freeLines += current.inflow
            previousAvailable.forEach { (categoryId, amount) ->
                if (amount < 0) freeLines += BreakdownLine.OverspendingLine(categoryId, month.minusMonth(), Money(amount, main))
            }
            monthAllocations.forEach { (categoryId, amount) ->
                freeLines += BreakdownLine.AllocationLine(categoryId, month, -Money(amount, main))
            }
            val cumulativeFree = Figure.of(main, freeLines).total.amountMinor
            allocations.keys.filter { it > month }.sorted().forEach { later ->
                val total = allocations.getValue(later).values.fold(0L, ::addExact)
                if (total != 0L) freeLines += BreakdownLine.FutureAllocationsLine(later, -Money(total, main))
            }

            active[month] = ActiveMonthData(Figure.of(main, freeLines), envelopes)
            previousAvailable = available
            previousFree = cumulativeFree
            month = month.plusMonth()
        }

        return BudgetLedger(input, last, active, buckets, allocations, converter)
    }
}

class BudgetLedger internal constructor(
    private val input: BudgetInput,
    /** The last month this ledger can show; later months need a new calculation. */
    val lastMonth: YearMonth,
    private val active: Map<YearMonth, ActiveMonthData>,
    private val buckets: Map<YearMonth, MonthBucket>,
    private val allocations: Map<YearMonth, Map<CategoryId, Long>>,
    private val converter: Converter,
) {
    val startMonth: YearMonth get() = input.startMonth
    val mainCurrency: CurrencyCode get() = input.mainCurrency

    /**
     * Operations of the budget that went to «Без категории» from the start month through today, newest first: the
     * spending to categorize. Incomes without a category are not here, they go to the free money.
     */
    fun uncategorized(): List<BreakdownLine.OperationLine> =
        buckets.entries
            .filter { (month, _) -> month >= input.startMonth }
            .flatMap { (_, bucket) -> bucket.activity[CategoryId.UNCATEGORIZED].orEmpty() }
            .filterIsInstance<BreakdownLine.OperationLine>()
            .sortedWith(compareByDescending<BreakdownLine.OperationLine> { it.date }.thenBy { it.operationId.value.toString() })

    /** [expected] must belong to [month]; they are shown next to the envelopes and never counted. */
    fun month(month: YearMonth, expected: List<ExpectedRecurring> = emptyList()): BudgetMonth {
        require(month <= lastMonth) { "Month $month is after the calculated range ending $lastMonth" }
        val main = input.mainCurrency
        val expectedWarnings = mutableListOf<BudgetWarning>()
        val expectedLines = HashMap<CategoryId, MutableList<BreakdownLine>>()
        for (item in expected) {
            val converted = converter.convert(item.amount, item.date)
            if (converted == null) {
                expectedWarnings += BudgetWarning.MissingRateForExpected(item.recurringOperationId, item.date, item.amount.currency)
            } else {
                expectedLines.getOrPut(item.categoryId) { mutableListOf() } += BreakdownLine.ExpectedRecurringLine(
                    item.recurringOperationId, item.date, item.amount, converted.rate, converted.money,
                )
            }
        }

        if (month < input.startMonth) {
            val bucket = buckets[month] ?: MonthBucket()
            val monthAllocations = allocations[month].orEmpty()
            val categories = LinkedHashSet<CategoryId>().apply {
                addAll(monthAllocations.keys)
                addAll(bucket.activity.keys)
            }
            val envelopes = categories.map { categoryId ->
                val allocated = monthAllocations[categoryId]
                    ?.let { listOf(BreakdownLine.AllocationLine(categoryId, month, Money(it, main))) }
                    .orEmpty()
                ReferenceEnvelope(
                    categoryId = categoryId,
                    allocated = Figure.of(main, allocated),
                    activity = Figure.of(main, bucket.activity[categoryId].orEmpty()),
                )
            }
            return BudgetMonth.BeforeStart(month, main, input.startMonth, envelopes, bucket.warnings + expectedWarnings)
        }

        val data = active.getValue(month)
        val shown = LinkedHashSet<CategoryId>().apply {
            add(CategoryId.UNCATEGORIZED)
            input.categories
                .filter { !it.archived && !it.isSystem && it.kind != CategoryKind.INCOME }
                .forEach { add(it.id) }
            data.envelopes.filterValues { !it.isEmpty }.keys.forEach(::add)
            addAll(expectedLines.keys)
        }
        val parentOf = input.categories.filter { it.parentId != null }.associate { it.id to it.parentId!! }
        val envelopes = shown.map { categoryId ->
            val envelope = data.envelopes[categoryId] ?: EnvelopeData.EMPTY
            val reserve = parentOf[categoryId]?.let { data.envelopes[it]?.available(main) }?.coerceAtLeast(0L) ?: 0L
            val carryover = Figure.of(main, envelope.carryover)
            val allocated = Figure.of(main, envelope.allocated)
            val activity = Figure.of(main, envelope.activity)
            Envelope(
                categoryId = categoryId,
                carryover = carryover,
                allocated = allocated,
                activity = activity,
                available = Figure.of(main, envelope.carryover + envelope.allocated + envelope.activity + envelope.coverage),
                expected = Figure.of(main, expectedLines[categoryId].orEmpty()),
                covered = Figure.of(main, envelope.coverage),
                groupReserve = Money(reserve, main),
            )
        }
        val warnings = buckets.entries
            .filter { (key, _) -> key >= input.startMonth }
            .sortedBy { it.key }
            .flatMap { (key, bucket) ->
                if (key <= month) bucket.warnings else bucket.warnings.filterIsInstance<BudgetWarning.MissingRateForAllocation>()
            }
        return BudgetMonth.Active(month, main, input.startMonth, data.free, envelopes, warnings + expectedWarnings)
    }
}

private fun addExact(a: Long, b: Long): Long {
    val sum = a + b
    if (((a xor sum) and (b xor sum)) < 0) throw ArithmeticException("Budget amount overflow")
    return sum
}

internal class MonthBucket {
    val inflow = mutableListOf<BreakdownLine>()
    val activity = LinkedHashMap<CategoryId, MutableList<BreakdownLine>>()
    val warnings = mutableListOf<BudgetWarning>()
}

internal data class EnvelopeData(
    val carryover: List<BreakdownLine>,
    val allocated: List<BreakdownLine>,
    val activity: List<BreakdownLine>,
    val coverage: List<BreakdownLine> = emptyList(),
) {
    val isEmpty: Boolean
        get() = carryover.isEmpty() && allocated.isEmpty() && activity.isEmpty() && coverage.isEmpty()

    fun available(currency: CurrencyCode): Long =
        Figure.of(currency, carryover + allocated + activity + coverage).total.amountMinor

    companion object {
        val EMPTY = EnvelopeData(emptyList(), emptyList(), emptyList())
    }
}

internal class ActiveMonthData(
    val free: Figure,
    val envelopes: Map<CategoryId, EnvelopeData>,
)

internal class Conversion(val money: Money, val rate: FixedDecimal?)

internal class Converter(private val mainCurrency: CurrencyCode, private val rates: RateTable) {
    fun convert(original: Money, date: LocalDate): Conversion? {
        if (original.currency == mainCurrency) return Conversion(original, null)
        val rate = rates.rateToMain(original.currency, date) ?: return null
        return Conversion(CurrencyConverter.convert(original, rate, mainCurrency), rate)
    }
}
