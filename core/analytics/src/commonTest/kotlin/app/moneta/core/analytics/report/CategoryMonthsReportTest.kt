package app.moneta.core.analytics.report

import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.baseInput
import app.moneta.core.analytics.cafe
import app.moneta.core.analytics.card
import app.moneta.core.analytics.food
import app.moneta.core.analytics.operationTemplate
import app.moneta.core.analytics.taxi
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val november = YearMonth(2026, 11)

private fun expense(number: Long, date: LocalDate, minor: Long, category: CategoryId) = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, number)), date = date, details = OperationDetails.Expense(card, minor, category, null),
)

private val book = AnalyticsBook.build(
    baseInput.copy(
        operations = listOf(
            expense(1, LocalDate(2026, 9, 1), 10_000, cafe),
            expense(2, LocalDate(2026, 10, 5), 30_000, cafe),
            expense(3, LocalDate(2026, 10, 6), 5_000, food),
            expense(4, LocalDate(2026, 11, 3), 50_000, cafe),
            expense(5, LocalDate(2026, 11, 4), 7_000, taxi),
            expense(6, LocalDate(2026, 11, 25), 99_000, cafe),
        ),
    ),
)

class CategoryMonthsReportTest {
    @Test
    fun `WHEN category has subcategories EXPECT their amounts and its own ones by month`() {
        // Prepare
        val expected = listOf(
            Triple(cafe, false, listOf(10_000L, 30_000L, 50_000L)),
            Triple(food, true, listOf(0L, 5_000L, 0L)),
        )

        // Do
        val actual = book.categoryMonths(november, 3).rows.first().children.map { row ->
            Triple(row.categoryId, row.isParentItself, row.cells.map { it.amount.amountMinor })
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN months are compared with categories report EXPECT same amounts`() {
        // Prepare
        val months = listOf(YearMonth(2026, 9), YearMonth(2026, 10), november)
        val expected = months.map { month -> book.categories(AnalyticsPeriod.Month(month)).rows.filter { it.amount.amountMinor != 0L }.associate { it.categoryId to it.amount } }

        // Do
        val report = book.categoryMonths(november, 3)
        val actual = months.indices.map { index ->
            report.rows.filter { it.cells[index].amount.amountMinor != 0L }.associate { it.categoryId to it.cells[index].amount }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN current month and months before history are in window EXPECT average without them`() {
        // Prepare
        val expected = 22_500L

        // Do
        val actual = book.categoryMonths(november, 6).rows.first().average?.amountMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only one month has ended EXPECT no average and no ratio`() {
        // Prepare
        val expected = Pair(null, null)

        // Do
        val row = book.categoryMonths(november, 2).rows.first()
        val actual = Pair(row.average, row.ratio(row.cells.last()))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is dearer than usual EXPECT ratio to average`() {
        // Prepare
        val expected = 50_000.0 / 22_500

        // Do
        val row = book.categoryMonths(november, 3).rows.first()
        val actual = row.ratio(row.cells.last())

        // Check
        assertEquals(expected, actual)
    }
}
