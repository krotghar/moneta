package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AMD
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.baseInput
import app.moneytracker.core.analytics.card
import app.moneytracker.core.analytics.food
import app.moneytracker.core.analytics.operationTemplate
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private fun expenseOn(n: Long, date: LocalDate, amount: Long) = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 9600 + n)), date = date, details = OperationDetails.Expense(card, amount, food, null),
)

private val march = AnalyticsPeriod.Month(YearMonth(2027, 3))
private val shortMonthsBook = AnalyticsBook.build(
    baseInput.copy(
        today = LocalDate(2027, 3, 30),
        operations = listOf(
            expenseOn(1, LocalDate(2026, 12, 29), 300_000), expenseOn(2, LocalDate(2026, 12, 31), 900_000),
            expenseOn(3, LocalDate(2027, 1, 30), 600_000), expenseOn(4, LocalDate(2027, 1, 31), 900_000),
            expenseOn(5, LocalDate(2027, 2, 28), 900_000), expenseOn(6, LocalDate(2027, 3, 5), 700_000),
        ),
    ),
)

private val fourthQuarter = AnalyticsPeriod.Quarter(2026, 4)
private val quarterBook = AnalyticsBook.build(
    baseInput.copy(
        operations = listOf(
            expenseOn(11, LocalDate(2026, 7, 10), 100_000), expenseOn(12, LocalDate(2026, 8, 10), 200_000),
            expenseOn(13, LocalDate(2026, 8, 25), 400_000), expenseOn(14, LocalDate(2026, 9, 10), 800_000),
            expenseOn(15, LocalDate(2026, 10, 5), 300_000), expenseOn(16, LocalDate(2026, 11, 10), 500_000),
        ),
    ),
)

private val customRange = AnalyticsPeriod.Custom(LocalDate(2026, 11, 5), LocalDate(2026, 11, 18))
private val customBook = AnalyticsBook.build(
    baseInput.copy(
        operations = listOf(
            expenseOn(21, LocalDate(2026, 10, 1), 50_000), expenseOn(22, LocalDate(2026, 10, 25), 100_000),
            expenseOn(23, LocalDate(2026, 11, 1), 200_000), expenseOn(24, LocalDate(2026, 11, 10), 300_000),
        ),
    ),
)

class ComparisonBasesTest {
    @Test
    fun `WHEN average of three has a short month among them EXPECT each month cut at the same day in categories`() {
        // Prepare
        val expected = Money(600_000, AMD)

        // Do
        val actual = shortMonthsBook.categories(march, ComparisonBase.AVERAGE_3).baseTotal

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN average of three has a short month among them EXPECT each month cut at the same day in compare`() {
        // Prepare
        val expected = Pair(Money(600_000, AMD), Money(700_000, AMD))

        // Do
        val report = shortMonthsBook.compare(march, ComparisonBase.AVERAGE_3)
        val actual = Pair(report.baseAmount, report.current)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN quarter compared with the previous one EXPECT base up to the same day of the quarter in categories`() {
        // Prepare
        val expected = Pair(Money(300_000, AMD), Money(800_000, AMD))

        // Do
        val report = quarterBook.categories(fourthQuarter)
        val actual = Pair(report.baseTotal, report.total)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN quarter compared with the previous one EXPECT base up to the same day of the quarter in compare`() {
        // Prepare
        val expected = Pair(Money(300_000, AMD), Money(800_000, AMD))

        // Do
        val report = quarterBook.compare(fourthQuarter)
        val actual = Pair(report.baseAmount, report.current)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN quarter compared with a year ago and history is short EXPECT base not available`() {
        // Prepare
        val expected = false

        // Do
        val actual = quarterBook.categories(fourthQuarter, ComparisonBase.YEAR_AGO).baseAvailable

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN custom range compared with the previous one EXPECT range of the same length before it in categories`() {
        // Prepare
        val expected = Pair(Money(300_000, AMD), Money(300_000, AMD))

        // Do
        val report = customBook.categories(customRange)
        val actual = Pair(report.baseTotal, report.total)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN custom range compared with the previous one EXPECT range of the same length before it in compare`() {
        // Prepare
        val expected = Pair(Money(300_000, AMD), Money(300_000, AMD))

        // Do
        val report = customBook.compare(customRange)
        val actual = Pair(report.baseAmount, report.current)

        // Check
        assertEquals(expected, actual)
    }
}
