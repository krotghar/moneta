package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AMD
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.baseInput
import app.moneytracker.core.analytics.card
import app.moneytracker.core.analytics.deposit
import app.moneytracker.core.analytics.food
import app.moneytracker.core.analytics.loan
import app.moneytracker.core.analytics.operationTemplate
import app.moneytracker.core.analytics.salary
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))
private val octoberMonth = YearMonth(2026, 10)

private val novemberSalary = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1201)), date = LocalDate(2026, 11, 5), details = OperationDetails.Income(card, 10_000_000, salary, null),
)
private val novemberFood = novemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 1202)), date = LocalDate(2026, 11, 6), details = OperationDetails.Expense(card, 2_000_000, food, null),
)
private val novemberToDeposit = novemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 1203)), date = LocalDate(2026, 11, 7), details = OperationDetails.Transfer(card, 3_000_000, deposit, 3_000_000, null),
)
private val novemberToLoan = novemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 1204)), date = LocalDate(2026, 11, 8), details = OperationDetails.Transfer(card, 1_000_000, loan, 1_000_000, null),
)
private val novemberFromDeposit = novemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 1205)), date = LocalDate(2026, 11, 9), details = OperationDetails.Transfer(deposit, 900_000, card, 900_000, null),
)
private val octoberSalary = novemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 1206)), date = LocalDate(2026, 10, 5), details = OperationDetails.Income(card, 10_000_000, salary, null),
)
private val octoberFood = novemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 1207)), date = LocalDate(2026, 10, 6), details = OperationDetails.Expense(card, 5_000_000, food, null),
)
private val novemberHeavyFood = novemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 1208)), date = LocalDate(2026, 11, 6), details = OperationDetails.Expense(card, 9_000_000, food, null),
)
private val novemberSmallSalary = novemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 1209)), details = OperationDetails.Income(card, 1_000_000, salary, null),
)
private val julySalary = novemberSalary.copy(
    id = OperationId(Uuid.fromLongs(0, 1210)), date = LocalDate(2026, 7, 10), details = OperationDetails.Income(card, 100_000, salary, null),
)
private val augustSalary = julySalary.copy(
    id = OperationId(Uuid.fromLongs(0, 1211)), date = LocalDate(2026, 8, 10), details = OperationDetails.Income(card, 200_000, salary, null),
)
private val septemberSalary = julySalary.copy(
    id = OperationId(Uuid.fromLongs(0, 1212)), date = LocalDate(2026, 9, 10), details = OperationDetails.Income(card, 300_000, salary, null),
)
private val juneSalary = julySalary.copy(
    id = OperationId(Uuid.fromLongs(0, 1213)), date = LocalDate(2026, 6, 10), details = OperationDetails.Income(card, 50_000, salary, null),
)

private fun reportOf(vararg operations: Operation) =
    AnalyticsBook.build(baseInput.copy(operations = operations.toList())).incomeExpense(november)

class IncomeExpenseReportTest {
    @Test
    fun `WHEN money moved to deposit EXPECT it in savings transfers and not in expense`() {
        // Prepare
        val expected = IncomeExpense(
            income = Money(10_000_000, AMD), expense = Money(2_000_000, AMD), savingsTransfers = Money(3_000_000, AMD),
            savings = Money(8_000_000, AMD), savingsRate = 0.8,
        )

        // Do
        val actual = reportOf(novemberSalary, novemberFood, novemberToDeposit).totals

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money paid to loan EXPECT it is expense`() {
        // Prepare
        val expected = Money(3_000_000, AMD)

        // Do
        val actual = reportOf(novemberSalary, novemberFood, novemberToLoan).totals.expense

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money brought back from savings EXPECT no income and negative savings transfers`() {
        // Prepare
        val expected = Pair(Money(0, AMD), Money(-900_000, AMD))

        // Do
        val totals = reportOf(novemberFromDeposit).totals
        val actual = Pair(totals.income, totals.savingsTransfers)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month has no income EXPECT no savings rate`() {
        // Prepare
        val expected = null

        // Do
        val actual = reportOf(novemberFood).totals.savingsRate

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN average savings rate asked EXPECT current month left out`() {
        // Prepare
        val expected = 0.5

        // Do
        val actual = reportOf(octoberSalary, octoberFood, novemberSmallSalary, novemberHeavyFood).averageSavingsRate

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN quarter reported EXPECT totals of its three months while the window holds six`() {
        // Prepare
        val expected = Pair(Money(600_000, AMD), 6)

        // Do
        val report = AnalyticsBook.build(
            baseInput.copy(operations = listOf(juneSalary, julySalary, augustSalary, septemberSalary)),
        ).incomeExpense(AnalyticsPeriod.Quarter(2026, 3))
        val actual = Pair(report.totals.income, report.months.size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN current month reported EXPECT its window month partial and the previous full`() {
        // Prepare
        val expected = listOf(octoberMonth to false, YearMonth(2026, 11) to true)

        // Do
        val months = reportOf(octoberSalary).months.takeLast(2)
        val actual = months.map { it.month to it.isPartial }

        // Check
        assertEquals(expected, actual)
    }
}
