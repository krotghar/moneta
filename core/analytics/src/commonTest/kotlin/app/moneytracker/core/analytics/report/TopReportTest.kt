package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AMD
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.baseInput
import app.moneytracker.core.analytics.card
import app.moneytracker.core.analytics.deposit
import app.moneytracker.core.analytics.food
import app.moneytracker.core.analytics.operationTemplate
import app.moneytracker.core.analytics.salary
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))

private val twelveExpenses: List<Operation> = (1..12).map { n ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 1600L + n)), date = LocalDate(2026, 11, n),
        details = OperationDetails.Expense(card, n * 1_000L, food, null),
    )
}
private val ruleExpense = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1630)), date = LocalDate(2026, 11, 13),
    details = OperationDetails.Expense(card, 50_000, food, null), recurringOperationId = RecurringOperationId(Uuid.fromLongs(0, 1)),
)
private val salaryIncome = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1631)), date = LocalDate(2026, 11, 14), details = OperationDetails.Income(card, 900_000, salary, null),
)
private val savingsReturn = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1632)), date = LocalDate(2026, 11, 15), details = OperationDetails.Transfer(deposit, 700_000, card, 700_000, null),
)

private val twelveBook = AnalyticsBook.build(baseInput.copy(operations = twelveExpenses))

class TopReportTest {
    @Test
    fun `WHEN twelve expenses reported EXPECT ten biggest with the total of all`() {
        // Prepare
        val expected = Triple(10, Money(75_000, AMD), Money(78_000, AMD))

        // Do
        val report = twelveBook.top(november)
        val actual = Triple(report.rows.size, report.topSum, report.total)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN top reported EXPECT ranks from one and share of the total`() {
        // Prepare
        val expected = Triple(1, twelveExpenses.last().id, 12_000.0 / 78_000)

        // Do
        val first = twelveBook.top(november).rows.first()
        val actual = Triple(first.rank, first.flow.operationId, first.share)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recurring excluded EXPECT operation of a rule left out`() {
        // Prepare
        val expected = Pair(listOf(ruleExpense.id), false)

        // Do
        val book = AnalyticsBook.build(baseInput.copy(operations = twelveExpenses + ruleExpense))
        val withRule = book.top(november, limit = 1).rows.map { it.flow.operationId }
        val withoutRule = book.top(november, excludeRecurring = true, limit = 1).rows.any { it.flow.operationId == ruleExpense.id }
        val actual = Pair(withRule, withoutRule)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN incomes reported EXPECT income without money brought back from savings`() {
        // Prepare
        val expected = listOf(salaryIncome.id)

        // Do
        val book = AnalyticsBook.build(baseInput.copy(operations = listOf(salaryIncome, savingsReturn)))
        val actual = book.top(november, TopKind.INCOMES).rows.map { it.flow.operationId }

        // Check
        assertEquals(expected, actual)
    }
}
