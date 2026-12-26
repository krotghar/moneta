package app.moneta.core.analytics

import app.moneta.core.analytics.report.pace
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetCalculator
import app.moneta.core.budget.BudgetInput
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val counterparty = PayeeId(Uuid.fromLongs(0, 41))
private val september = YearMonth(2026, 9)
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)

private val septemberSalary = Operation(
    OperationId(Uuid.fromLongs(0, 701)), LocalDate(2026, 9, 5), OperationDetails.Income(card, 100_000, salary, null),
    null, emptySet(), null, null, null, meta,
)
private val septemberCafe = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 702)), date = LocalDate(2026, 9, 7), details = OperationDetails.Expense(card, 3_000, cafe, null),
)
private val septemberRefund = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 703)), date = LocalDate(2026, 9, 9), details = OperationDetails.Income(card, 500, food, null),
)
private val octoberTaxi = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 704)), date = LocalDate(2026, 10, 3), details = OperationDetails.Expense(card, 2_000, taxi, null),
)
private val octoberDebtGiven = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 705)), date = LocalDate(2026, 10, 4),
    details = OperationDetails.Debt(card, 1_000, DebtDirection.GIVEN, counterparty),
)
private val octoberDebtGivenFromFood = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 715)), date = LocalDate(2026, 10, 7),
    details = OperationDetails.Debt(card, 1_200, DebtDirection.GIVEN, counterparty, food),
)
private val octoberDebtReceived = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 706)), date = LocalDate(2026, 10, 5),
    details = OperationDetails.Debt(card, 700, DebtDirection.RECEIVED, counterparty),
)
private val octoberToDeposit = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 707)), date = LocalDate(2026, 10, 6),
    details = OperationDetails.Transfer(card, 10_000, deposit, 10_000, null),
)
private val octoberFromDeposit = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 708)), date = LocalDate(2026, 10, 20),
    details = OperationDetails.Transfer(deposit, 4_000, card, 4_000, null),
)
private val octoberToLoan = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 709)), date = LocalDate(2026, 10, 21),
    details = OperationDetails.Transfer(card, 5_000, loan, 5_000, taxi),
)
private val octoberToLoanUncategorized = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 716)), date = LocalDate(2026, 10, 24),
    details = OperationDetails.Transfer(card, 3_000, loan, 3_000, null),
)
private val octoberFromLoan = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 710)), date = LocalDate(2026, 10, 22),
    details = OperationDetails.Transfer(loan, 1_000, card, 1_000, null),
)
private val octoberToCash = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 711)), date = LocalDate(2026, 10, 23),
    details = OperationDetails.Transfer(card, 800, cash, 800, null),
)
private val novemberDollarExpense = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 712)), date = LocalDate(2026, 11, 3), details = OperationDetails.Expense(usdCard, 1_000, food, null),
)
private val novemberDollarIncome = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 713)), date = LocalDate(2026, 11, 12), details = OperationDetails.Income(usdCard, 2_000, bonus, null),
)
private val novemberFutureExpense = septemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 714)), date = LocalDate(2026, 11, 25), details = OperationDetails.Expense(card, 9_000, food, null),
)

private val paritySample = listOf(
    septemberSalary, septemberCafe, septemberRefund, octoberTaxi, octoberDebtGiven, octoberDebtGivenFromFood, octoberDebtReceived, octoberToDeposit,
    octoberFromDeposit, octoberToLoan, octoberToLoanUncategorized, octoberFromLoan, octoberToCash, novemberDollarExpense, novemberDollarIncome,
    novemberFutureExpense,
)
private val parityInput = baseInput.copy(operations = paritySample)

class BudgetParityTest {
    @Test
    fun `WHEN months after budget start compared EXPECT envelope spending and inflows equal to the budget ledger`() {
        // Prepare
        val ledger = BudgetCalculator.calculate(
            BudgetInput(AMD, september, parityInput.accounts, parityInput.categories, paritySample, emptyList(), parityInput.rates, today),
            november,
        )
        val expected = listOf(september, october, november).associateWith { month ->
            val active = ledger.month(month) as BudgetMonth.Active
            val spending = active.envelopes
                .associate { it.categoryId to -it.activity.total.amountMinor }
                .filterValues { it != 0L }
            val inflow = active.free.lines.filterIsInstance<BreakdownLine.OperationLine>().sumOf { it.amount.amountMinor }
            spending to inflow
        }

        // Do
        val book = AnalyticsBook.build(parityInput)
        val actual = listOf(september, october, november).associateWith { month ->
            val spending: Map<CategoryId, Long> = book.byMonth[month]?.expenseByCategory.orEmpty().filterValues { it != 0L }
            val ofMonth = book.flows.filter { it.date.let { d -> YearMonth(d.year, d.month.ordinal + 1) } == month }
            val inflow = ofMonth.filter { it.type == FlowType.INCOME }.sumOf { it.amount.amountMinor } -
                ofMonth.filter { it.type == FlowType.SET_ASIDE }.sumOf { it.amount.amountMinor }
            spending to inflow
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sample has overspent subcategory with a refunded parent EXPECT budget covers it outside of activity`() {
        // Prepare
        val ledger = BudgetCalculator.calculate(
            BudgetInput(AMD, september, parityInput.accounts, parityInput.categories, paritySample, emptyList(), parityInput.rates, today),
            september,
        )
        val expected = true

        // Do
        val envelope = (ledger.month(september) as BudgetMonth.Active).envelopes.first { it.categoryId == cafe }
        val actual = envelope.covered.lines.isNotEmpty() && envelope.activity.lines.none { it !is BreakdownLine.OperationLine }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit transfer and loan repayment have no envelope EXPECT only the loan is left without category`() {
        // Prepare
        val toDeposit = septemberSalary.copy(
            id = OperationId(Uuid.fromLongs(0, 717)), date = LocalDate(2026, 11, 4),
            details = OperationDetails.Transfer(card, 10_000, deposit, 10_000, null),
        )
        val toLoan = toDeposit.copy(
            id = OperationId(Uuid.fromLongs(0, 718)), details = OperationDetails.Transfer(card, 3_000, loan, 3_000, null),
        )
        val input = parityInput.copy(operations = listOf(toDeposit, toLoan))
        val ledger = BudgetCalculator.calculate(
            BudgetInput(AMD, november, input.accounts, input.categories, input.operations, emptyList(), input.rates, today),
            november,
        )
        val free = (ledger.month(november) as BudgetMonth.Active).free.lines.filterIsInstance<BreakdownLine.OperationLine>()
        val expected = Triple(
            listOf(toLoan.id) to listOf(toDeposit.id),
            mapOf(toDeposit.id to FlowType.SET_ASIDE, toLoan.id to FlowType.EXPENSE),
            Money(3_000, AMD) to Money(3_000, AMD),
        )

        // Do
        val book = AnalyticsBook.build(input)
        val pace = book.pace(AnalyticsPeriod.Month(november))
        val actual = Triple(
            ledger.uncategorized().map { it.operationId } to free.map { it.operationId },
            book.flows.associate { it.operationId to it.type },
            pace.uncategorizedSpent to pace.spent,
        )

        // Check
        assertEquals(expected, actual)
    }
}
