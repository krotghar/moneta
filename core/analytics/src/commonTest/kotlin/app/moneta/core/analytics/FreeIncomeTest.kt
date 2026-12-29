package app.moneta.core.analytics

import app.moneta.core.analytics.report.incomeExpense
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetCalculator
import app.moneta.core.budget.BudgetInput
import app.moneta.core.budget.BudgetMonth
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

private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val friend = PayeeId(Uuid.fromLongs(0, 41))

private val octoberSalary = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 801)), date = LocalDate(2026, 10, 5), details = OperationDetails.Income(card, 800_000, salary, null),
)
private val novemberSalary = octoberSalary.copy(id = OperationId(Uuid.fromLongs(0, 802)), date = LocalDate(2026, 11, 5))
private val octoberDebt = octoberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 803)), date = LocalDate(2026, 10, 6), details = OperationDetails.Debt(card, 50_000, DebtDirection.RECEIVED, friend),
)
private val novemberDebt = octoberDebt.copy(id = OperationId(Uuid.fromLongs(0, 804)), date = LocalDate(2026, 11, 6))
private val octoberFromDeposit = octoberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 805)), date = LocalDate(2026, 10, 7), details = OperationDetails.Transfer(deposit, 100_000, card, 100_000, null),
)
private val novemberFromDeposit = octoberFromDeposit.copy(id = OperationId(Uuid.fromLongs(0, 806)), date = LocalDate(2026, 11, 7))
private val octoberFromLoan = octoberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 807)), date = LocalDate(2026, 10, 8), details = OperationDetails.Transfer(loan, 20_000, card, 20_000, null),
)

/** «Доходы» of «Из чего „Свободно“» and the income of «Доходы и расходы», of October and November. */
private fun incomes(operations: List<Operation>): Pair<List<Long>, List<Long>> {
    val input = baseInput.copy(operations = operations)
    val ledger = BudgetCalculator.calculate(
        BudgetInput(AMD, YearMonth(2026, 9), input.accounts, input.categories, operations, emptyList(), input.rates, today), november,
    )
    val book = AnalyticsBook.build(input)
    val months = listOf(october, november)
    return months.map { month ->
        (ledger.month(month) as BudgetMonth.Active).free.lines.filterIsInstance<BreakdownLine.OperationLine>()
            .filter { it.amount.amountMinor >= 0 && !it.fromSavings }.sumOf { it.amount.amountMinor }
    } to months.map { book.incomeExpense(AnalyticsPeriod.Month(it)).totals.income.amountMinor }
}

class FreeIncomeTest {

    @Test
    fun `WHEN months have only salaries EXPECT the same income in both places`() {
        // Prepare
        val expected = listOf(800_000L, 800_000L) to listOf(800_000L, 800_000L)

        // Do
        val actual = incomes(listOf(octoberSalary, novemberSalary))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debts were returned EXPECT them counted as income in both places`() {
        // Prepare
        val expected = listOf(850_000L, 850_000L) to listOf(850_000L, 850_000L)

        // Do
        val actual = incomes(listOf(octoberSalary, octoberDebt, novemberSalary, novemberDebt))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money was taken from a deposit EXPECT the same income in both places`() {
        // Prepare
        val expected = listOf(800_000L, 800_000L) to listOf(800_000L, 800_000L)

        // Do
        val actual = incomes(listOf(octoberSalary, octoberFromDeposit, novemberSalary, novemberFromDeposit))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money came from a loan EXPECT it counted as income in both places`() {
        // Prepare
        val expected = listOf(820_000L, 800_000L) to listOf(820_000L, 800_000L)

        // Do
        val actual = incomes(listOf(octoberSalary, octoberFromLoan, novemberSalary))

        // Check
        assertEquals(expected, actual)
    }
}
