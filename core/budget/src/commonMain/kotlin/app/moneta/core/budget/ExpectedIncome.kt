package app.moneta.core.budget

import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.RecurringOperation
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

/** Planned inflows to free money dated after today up to the end of the month: reference only, never counted (P14). */
data class ExpectedIncome(val items: List<ExpectedInflow>, val total: Money?) {
    companion object {
        val NONE = ExpectedIncome(emptyList(), null)
    }
}

/** Where an expected inflow comes from: a dated operation or an awaited occurrence of a recurring rule. */
sealed interface InflowSource {
    data class FromOperation(val operation: Operation) : InflowSource

    data class FromRecurring(val rule: RecurringOperation, val date: LocalDate) : InflowSource
}

/**
 * [line] — the inflow as free money would get it on its date (main currency); [source] — where it comes from, for
 * names. [due] — an occurrence of a rule dated before today that is still not posted («просрочена»); today's one is not.
 */
data class ExpectedInflow(val source: InflowSource, val line: BreakdownLine, val due: Boolean = false) {
    constructor(operation: Operation, line: BreakdownLine.OperationLine) : this(InflowSource.FromOperation(operation), line)

    /** The operation of the inflow; `null` for an occurrence of a rule. */
    val operation: Operation? get() = (source as? InflowSource.FromOperation)?.operation
}

/**
 * Classifies inflows as [BudgetCalculator.calculate] does, by the same [BudgetFlowRules]. Only reads the input; the
 * budget figures never include what is found here.
 */
object ExpectedIncomeCalculator {

    /**
     * Operations dated after today up to the end of the month, and the awaited [recurring] occurrences up to the
     * end of the month: today's and overdue ones too, because nothing of them is in the free money yet.
     */
    fun calculate(input: BudgetInput, month: YearMonth, recurring: List<PlannedOccurrence> = emptyList()): ExpectedIncome {
        val last = month.lastDay
        val converter = Converter(input.mainCurrency, input.rates)
        val accounts = input.accounts.associateBy { it.id }
        val expenseCategories = input.categories.filter { it.kind == CategoryKind.EXPENSE }.map { it.id }.toSet()
        val flows = BudgetFlowRules(input.accounts, input.mainCurrency, expenseCategories)

        fun convert(inflow: BudgetFlow, original: Money, date: LocalDate): Conversion? =
            if (inflow.mainAmountMinor != null) {
                Conversion(Money(inflow.mainAmountMinor, input.mainCurrency), null)
            } else {
                converter.convert(original, date)
            }

        val items = mutableListOf<ExpectedInflow>()
        // Dated operations are expected only up to a month end that is still ahead; the rule occurrences are not.
        for (operation in if (last <= input.today) emptyList() else input.operations.sortedBy { it.date }) {
            if (operation.date <= input.today || operation.date > last) continue
            val inflow = flows.inflowOf(operation.details) ?: continue
            val original = Money(inflow.amountMinor, accounts.getValue(inflow.accountId).currency)
            val converted = convert(inflow, original, operation.date) ?: continue
            items += ExpectedInflow(
                InflowSource.FromOperation(operation),
                BreakdownLine.OperationLine(
                    operationId = operation.id,
                    date = operation.date,
                    kind = operation.details.kind,
                    accountId = inflow.accountId,
                    categoryId = inflow.categoryId,
                    original = original,
                    rate = converted.rate,
                    amount = converted.money,
                ),
            )
        }
        for (occurrence in recurring) {
            if (occurrence.date > last) continue
            val inflow = flows.inflowOf(occurrence.rule.details) ?: continue
            val original = Money(inflow.amountMinor, accounts.getValue(inflow.accountId).currency)
            val converted = convert(inflow, original, occurrence.date) ?: continue
            items += ExpectedInflow(
                InflowSource.FromRecurring(occurrence.rule, occurrence.date),
                BreakdownLine.ExpectedRecurringLine(
                    recurringOperationId = occurrence.rule.id,
                    date = occurrence.date,
                    original = original,
                    rate = converted.rate,
                    amount = converted.money,
                ),
                due = occurrence.date < input.today,
            )
        }
        if (items.isEmpty()) return ExpectedIncome.NONE
        val ordered = items.sortedWith(compareBy<ExpectedInflow> { it.date }.thenByDescending { it.line.amount.amountMinor })
        return ExpectedIncome(ordered, items.map { it.line.amount }.sum(input.mainCurrency))
    }
}

/** The date of the inflow: of the operation or of the planned occurrence. */
val ExpectedInflow.date: LocalDate
    get() = when (val source = source) {
        is InflowSource.FromOperation -> source.operation.date
        is InflowSource.FromRecurring -> source.date
    }
