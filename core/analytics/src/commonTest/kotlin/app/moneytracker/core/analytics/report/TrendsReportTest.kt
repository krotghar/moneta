package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AMD
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.baseInput
import app.moneytracker.core.analytics.card
import app.moneytracker.core.analytics.food
import app.moneytracker.core.analytics.operationTemplate
import app.moneytracker.core.analytics.taxi
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.uuid.Uuid

private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))
private val thirdQuarter = AnalyticsPeriod.Quarter(2026, 3)

/** One food expense on the 10th of each month starting with May. */
private fun monthly(first: Long, amounts: List<Long>) = amounts.mapIndexed { index, amount ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, first + index)), date = LocalDate(2026, 5 + index, 10),
        details = OperationDetails.Expense(card, amount, food, null),
    )
}

private val rising5of5 = monthly(3000, listOf(1_000_000, 1_100_000, 1_200_000, 1_300_000, 1_400_000, 1_500_000))
private val rising4of5 = monthly(3100, listOf(1_000_000, 1_200_000, 1_100_000, 1_300_000, 1_400_000, 1_500_000))
private val rising3of5 = monthly(3200, listOf(1_000_000, 1_500_000, 1_000_000, 1_600_000, 1_000_000, 2_000_000))
private val falling5of5 = monthly(3300, listOf(1_500_000, 1_400_000, 1_300_000, 1_200_000, 1_100_000, 1_000_000))
private val belowThreshold = monthly(3400, listOf(499_700, 499_800, 499_900, 500_000, 500_100, 500_200)).map { it }
private val historyAnchor = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 3500)), date = LocalDate(2026, 1, 10), details = OperationDetails.Expense(card, 1_000, taxi, null),
)
private val novemberFood = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 3501)), date = LocalDate(2026, 11, 5), details = OperationDetails.Expense(card, 9_000_000, food, null),
)
private val twoMonths = listOf(
    operationTemplate.copy(id = OperationId(Uuid.fromLongs(0, 3502)), date = LocalDate(2026, 9, 5), details = OperationDetails.Expense(card, 1_000_000, food, null)),
    operationTemplate.copy(id = OperationId(Uuid.fromLongs(0, 3503)), date = LocalDate(2026, 10, 5), details = OperationDetails.Expense(card, 1_000_000, food, null)),
)

private fun readyOf(operations: List<Operation>, period: AnalyticsPeriod = november): TrendsReport.Ready {
    val report = AnalyticsBook.build(baseInput.copy(operations = operations)).trends(period)
    assertIs<TrendsReport.Ready>(report)
    return report
}

class TrendsReportTest {
    @Test
    fun `WHEN spending grows five months of five EXPECT rising with streak of five`() {
        // Prepare
        val expected = Triple(TrendDirection.RISING, 5, Money(100_000, AMD))

        // Do
        val trend = readyOf(rising5of5 + listOf(historyAnchor)).rising.single()
        val actual = Triple(trend.direction, trend.streakMonths, trend.slopePerMonth)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending grows four steps of five EXPECT rising with streak of three`() {
        // Prepare
        val expected = Pair(TrendDirection.RISING, 3)

        // Do
        val trend = readyOf(rising4of5 + listOf(historyAnchor)).rising.single()
        val actual = Pair(trend.direction, trend.streakMonths)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending grows three steps of five with positive slope EXPECT no trend`() {
        // Prepare
        val expected = Triple(emptyList<CategoryTrend>(), emptyList<CategoryTrend>(), listOf(food))

        // Do
        val report = readyOf(rising3of5 + listOf(historyAnchor))
        val actual = Triple(report.rising, report.falling, report.withoutTrend)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending falls steadily EXPECT falling trend with streak of five`() {
        // Prepare
        val expected = Triple(TrendDirection.FALLING, 5, Money(-100_000, AMD))

        // Do
        val trend = readyOf(falling5of5 + listOf(historyAnchor)).falling.single()
        val actual = Triple(trend.direction, trend.streakMonths, trend.slopePerMonth)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN average is below 5 000 EXPECT category in no group`() {
        // Prepare
        val expected = Triple(emptyList<CategoryTrend>(), emptyList<CategoryTrend>(), emptyList<Any>())

        // Do
        val report = readyOf(belowThreshold + listOf(historyAnchor))
        val actual = Triple(report.rising, report.falling, report.withoutTrend)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN current month is not over EXPECT window of six full months before it`() {
        // Prepare
        val expected = (5..10).map { YearMonth(2026, it) }

        // Do
        val actual = readyOf(rising5of5 + listOf(novemberFood, historyAnchor)).window

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN quarter asked EXPECT window ending with its last month`() {
        // Prepare
        val expected = YearMonth(2026, 9)

        // Do
        val actual = readyOf(rising5of5 + listOf(historyAnchor), thirdQuarter).window.last()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only two full months of history EXPECT not enough history`() {
        // Prepare
        val expected = TrendsReport.NotEnoughHistory(2)

        // Do
        val actual = AnalyticsBook.build(baseInput.copy(operations = twoMonths)).trends(november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a month of the window is empty EXPECT zero in the series`() {
        // Prepare
        val expected = listOf(0L, 1_100_000L, 1_200_000L, 1_300_000L, 1_400_000L, 1_500_000L)

        // Do
        val trend = readyOf(rising5of5.drop(1) + listOf(historyAnchor)).rising.single()
        val actual = trend.series.map { it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }
}
