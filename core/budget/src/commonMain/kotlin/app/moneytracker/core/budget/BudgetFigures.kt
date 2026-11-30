package app.moneytracker.core.budget

import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.money.sum
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

/** A budget number together with the lines it is made of: `total` is always the sum of `lines`. */
data class Figure(val total: Money, val lines: List<BreakdownLine>) {
    companion object {
        fun of(currency: CurrencyCode, lines: List<BreakdownLine>): Figure =
            Figure(lines.map { it.amount }.sum(currency), lines)
    }
}

/** `amount` is the line's signed contribution to its figure, in the main currency. */
sealed interface BreakdownLine {
    val amount: Money

    /** `original` is in the account currency; `rate` is set when a rate from the rate table was used. */
    data class OperationLine(
        val operationId: OperationId,
        val date: LocalDate,
        val kind: OperationKind,
        val accountId: AccountId,
        val categoryId: CategoryId?,
        val original: Money,
        val rate: FixedDecimal?,
        override val amount: Money,
    ) : BreakdownLine

    /** Balance of a budget account before the budget start month (P6 clean start). */
    data class OpeningBalanceLine(
        val accountId: AccountId,
        val asOf: LocalDate,
        val original: Money,
        val rate: FixedDecimal?,
        override val amount: Money,
    ) : BreakdownLine

    /** Start balance of a budget account opened after the budget start. */
    data class AccountStartBalanceLine(
        val accountId: AccountId,
        val date: LocalDate,
        val original: Money,
        val rate: FixedDecimal?,
        override val amount: Money,
    ) : BreakdownLine

    data class AllocationLine(
        val categoryId: CategoryId,
        val month: YearMonth,
        override val amount: Money,
    ) : BreakdownLine

    /** Positive remainder of the envelope in [fromMonth]. */
    data class CarryoverLine(
        val categoryId: CategoryId,
        val fromMonth: YearMonth,
        override val amount: Money,
    ) : BreakdownLine

    /** Negative remainder of the envelope in [month], taken from the next month's free money. */
    data class OverspendingLine(
        val categoryId: CategoryId,
        val month: YearMonth,
        override val amount: Money,
    ) : BreakdownLine

    /** Free money left in [fromMonth] before allocations to later months were taken out. */
    data class PreviousFreeLine(
        val fromMonth: YearMonth,
        override val amount: Money,
    ) : BreakdownLine

    /** Allocations already made to the later [month]; negative. */
    data class FutureAllocationsLine(
        val month: YearMonth,
        override val amount: Money,
    ) : BreakdownLine

    data class ExpectedRecurringLine(
        val recurringOperationId: RecurringOperationId,
        val date: LocalDate,
        val original: Money,
        val rate: FixedDecimal?,
        override val amount: Money,
    ) : BreakdownLine
}

/** An amount that is left out of the budget because there is no rate to the main currency. */
sealed interface BudgetWarning {
    val currency: CurrencyCode

    data class MissingRateForOperation(
        val operationId: OperationId,
        val date: LocalDate,
        override val currency: CurrencyCode,
    ) : BudgetWarning

    data class MissingRateForBalance(
        val accountId: AccountId,
        val date: LocalDate,
        override val currency: CurrencyCode,
    ) : BudgetWarning

    data class MissingRateForAllocation(
        val categoryId: CategoryId,
        val month: YearMonth,
        override val currency: CurrencyCode,
    ) : BudgetWarning

    data class MissingRateForExpected(
        val recurringOperationId: RecurringOperationId,
        val date: LocalDate,
        override val currency: CurrencyCode,
    ) : BudgetWarning
}

/** available = carryover + allocated + activity; activity is negative for spending. */
data class Envelope(
    val categoryId: CategoryId,
    val carryover: Figure,
    val allocated: Figure,
    val activity: Figure,
    val available: Figure,
    /** Reference only (P4): never part of [available]. */
    val expected: Figure,
) {
    val isOverspent: Boolean get() = available.total.amountMinor < 0
    val expectedExceedsAvailable: Boolean get() = expected.total.amountMinor > available.total.amountMinor
}

/** Allocations and spending of a month before the budget start, kept for "plan vs fact" (P6). */
data class ReferenceEnvelope(
    val categoryId: CategoryId,
    val allocated: Figure,
    val activity: Figure,
)

sealed interface BudgetMonth {
    val month: YearMonth
    val mainCurrency: CurrencyCode
    val startMonth: YearMonth
    val warnings: List<BudgetWarning>

    data class Active(
        override val month: YearMonth,
        override val mainCurrency: CurrencyCode,
        override val startMonth: YearMonth,
        /** "Free to assign": what is left after allocations to this and all later months. */
        val free: Figure,
        val envelopes: List<Envelope>,
        override val warnings: List<BudgetWarning>,
    ) : BudgetMonth

    data class BeforeStart(
        override val month: YearMonth,
        override val mainCurrency: CurrencyCode,
        override val startMonth: YearMonth,
        val envelopes: List<ReferenceEnvelope>,
        override val warnings: List<BudgetWarning>,
    ) : BudgetMonth
}
