package app.moneta.core.analytics.report

import app.moneta.core.analytics.AMD
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.baseInput
import app.moneta.core.analytics.card
import app.moneta.core.analytics.food
import app.moneta.core.analytics.meta
import app.moneta.core.analytics.operationTemplate
import app.moneta.core.analytics.taxi
import app.moneta.core.model.budget.BudgetAllocation
import app.moneta.core.model.budget.BudgetAllocationId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.uuid.Uuid

private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))
private val october = AnalyticsPeriod.Month(YearMonth(2026, 10))

private val octoberEarly = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 5001)), date = LocalDate(2026, 10, 5), details = OperationDetails.Expense(card, 100_000, food, null),
)
private val octoberLate = octoberEarly.copy(
    id = OperationId(Uuid.fromLongs(0, 5002)), date = LocalDate(2026, 10, 25), details = OperationDetails.Expense(card, 500_000, food, null),
)
private val novemberSpending = octoberEarly.copy(
    id = OperationId(Uuid.fromLongs(0, 5003)), date = LocalDate(2026, 11, 3), details = OperationDetails.Expense(card, 40_000, food, null),
)
private val novemberFuture = octoberEarly.copy(
    id = OperationId(Uuid.fromLongs(0, 5004)), date = LocalDate(2026, 11, 25), details = OperationDetails.Expense(card, 70_000, food, null),
)
private val novemberFoodEven = octoberEarly.copy(
    id = OperationId(Uuid.fromLongs(0, 5005)), date = LocalDate(2026, 11, 4), details = OperationDetails.Expense(card, 690_000, food, null),
)
private val novemberFoodFaster = novemberFoodEven.copy(
    id = OperationId(Uuid.fromLongs(0, 5006)), details = OperationDetails.Expense(card, 710_000, food, null),
)
private val novemberFoodWarning = novemberFoodEven.copy(
    id = OperationId(Uuid.fromLongs(0, 5007)), details = OperationDetails.Expense(card, 950_000, food, null),
)
private val novemberFoodPaid = novemberFoodEven.copy(
    id = OperationId(Uuid.fromLongs(0, 5010)), details = OperationDetails.Expense(card, 1_000_000, food, null),
)
private val novemberTaxi = novemberFoodEven.copy(
    id = OperationId(Uuid.fromLongs(0, 5008)), details = OperationDetails.Expense(card, 100_000, taxi, null),
)
private val foodNovemberAllocation = BudgetAllocation(
    BudgetAllocationId(Uuid.fromLongs(0, 5101)), food, YearMonth(2026, 11), Money(1_000_000, AMD), null, meta,
)
private val novemberUncategorized = novemberFoodEven.copy(
    id = OperationId(Uuid.fromLongs(0, 5009)), details = OperationDetails.Expense(card, 30_000, null, null),
)
private val foodOctoberAllocation = BudgetAllocation(
    BudgetAllocationId(Uuid.fromLongs(0, 5102)), food, YearMonth(2026, 10), Money(1_000_000, AMD), null, meta,
)
private val carryoverBook = AnalyticsBook.build(
    baseInput.copy(operations = listOf(octoberEarly, novemberSpending), allocations = listOf(foodOctoberAllocation, foodNovemberAllocation)),
)

private val februaryEarly = octoberEarly.copy(
    id = OperationId(Uuid.fromLongs(0, 5201)), date = LocalDate(2027, 2, 10), details = OperationDetails.Expense(card, 100_000, food, null),
)
private val februaryLate = octoberEarly.copy(
    id = OperationId(Uuid.fromLongs(0, 5202)), date = LocalDate(2027, 2, 25), details = OperationDetails.Expense(card, 200_000, food, null),
)
private val januaryAnchor = octoberEarly.copy(
    id = OperationId(Uuid.fromLongs(0, 5203)), date = LocalDate(2027, 1, 5), details = OperationDetails.Expense(card, 1_000, taxi, null),
)
private val marchSpending = octoberEarly.copy(
    id = OperationId(Uuid.fromLongs(0, 5204)), date = LocalDate(2027, 3, 5), details = OperationDetails.Expense(card, 50_000, food, null),
)

private val book = AnalyticsBook.build(baseInput.copy(operations = listOf(octoberEarly, octoberLate, novemberSpending, novemberFuture)))
private val marchBook = AnalyticsBook.build(
    baseInput.copy(
        operations = listOf(januaryAnchor, februaryEarly, februaryLate, marchSpending),
        today = LocalDate(2027, 3, 30),
        budgetStartMonth = YearMonth(2027, 1),
    ),
)
private val oneMonthBook = AnalyticsBook.build(baseInput.copy(operations = listOf(octoberEarly, novemberSpending)))

private fun envelopeBook(vararg operations: Operation) = AnalyticsBook.build(
    baseInput.copy(operations = operations.toList(), allocations = listOf(foodNovemberAllocation)),
)

private fun foodSpending(id: Long, date: LocalDate, minor: Long) = octoberEarly.copy(
    id = OperationId(Uuid.fromLongs(0, id)), date = date, details = OperationDetails.Expense(card, minor, food, null),
)
private val yearBook = AnalyticsBook.build(
    baseInput.copy(
        operations = listOf(
            foodSpending(5301, LocalDate(2025, 11, 5), 60_000),
            foodSpending(5302, LocalDate(2025, 11, 18), 5_000),
            foodSpending(5303, LocalDate(2025, 11, 19), 90_000),
            foodSpending(5304, LocalDate(2025, 11, 20), 8_000).copy(details = OperationDetails.Expense(card, 8_000, taxi, null)),
            octoberEarly,
            novemberSpending,
        ),
        allocations = listOf(foodNovemberAllocation),
    ),
)

/** Spending on 28 and 29 February 2028 and the whole of the shorter February of 2027 and 2029. */
private fun leapBook(today: LocalDate) = AnalyticsBook.build(
    baseInput.copy(
        operations = listOf(
            foodSpending(5311, LocalDate(2027, 2, 28), 10_000),
            foodSpending(5312, LocalDate(2028, 2, 28), 20_000),
            foodSpending(5313, LocalDate(2028, 2, 29), 7_000),
            foodSpending(5314, LocalDate(2029, 2, 10), 30_000),
        ),
        today = today,
    ),
)

private val september = AnalyticsPeriod.Month(YearMonth(2027, 9))

/** June to September 2027 with spending on the 30th and the 31st, and September a year before. */
private fun septemberBook(today: LocalDate) = AnalyticsBook.build(
    baseInput.copy(
        operations = listOf(
            foodSpending(5321, LocalDate(2026, 9, 30), 2_000),
            foodSpending(5322, LocalDate(2027, 6, 30), 3_000),
            foodSpending(5323, LocalDate(2027, 7, 10), 12_000),
            foodSpending(5324, LocalDate(2027, 7, 31), 6_000),
            foodSpending(5325, LocalDate(2027, 8, 10), 30_000),
            foodSpending(5326, LocalDate(2027, 8, 30), 9_000),
            foodSpending(5327, LocalDate(2027, 8, 31), 60_000),
            foodSpending(5328, LocalDate(2027, 8, 31), 500).copy(details = OperationDetails.Expense(card, 500, taxi, null)),
            foodSpending(5329, LocalDate(2027, 9, 5), 40_000),
        ),
        today = today,
        budgetStartMonth = YearMonth(2027, 6),
    ),
)

/** January and February of a common and of a leap year. */
private fun winterBook(year: Int, today: LocalDate) = AnalyticsBook.build(
    baseInput.copy(
        operations = listOf(
            foodSpending(5331, LocalDate(year, 1, 28), 1_000),
            foodSpending(5332, LocalDate(year, 1, 29), 20_000),
            foodSpending(5333, LocalDate(year, 1, 31), 300_000),
            foodSpending(5334, LocalDate(year, 2, 3), 5_000),
        ),
        today = today,
    ),
)

class PaceReportTest {
    @Test
    fun `WHEN 18th of november compared with october EXPECT base up to the 18th and its date`() {
        // Prepare
        val expected = Triple(Money(100_000, AMD), LocalDate(2026, 10, 18), Money(40_000, AMD))

        // Do
        val report = book.pace(november)
        val actual = Triple(report.baseThroughDay, report.baseDate, report.spent)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 30th of march compared with february EXPECT whole february by its last day`() {
        // Prepare
        val expected = Pair(Money(300_000, AMD), LocalDate(2027, 2, 28))

        // Do
        val report = marchBook.pace(AnalyticsPeriod.Month(YearMonth(2027, 3)))
        val actual = Pair(report.baseThroughDay, report.baseDate)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN average of three asked with one month of history EXPECT only that month used`() {
        // Prepare
        val expected = Pair(1, Money(100_000, AMD))

        // Do
        val report = oneMonthBook.pace(november, PaceBase.AVERAGE_3)
        val actual = Pair(report.baseMonthsUsed, report.baseThroughDay)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN quarter asked EXPECT pace of its last month`() {
        // Prepare
        val expected = YearMonth(2026, 12)

        // Do
        val actual = book.pace(AnalyticsPeriod.Quarter(2026, 4)).month

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN past month asked EXPECT it through its last day`() {
        // Prepare
        val expected = Pair(LocalDate(2026, 10, 31), 31)

        // Do
        val report = book.pace(october)
        val actual = Pair(report.through, report.cumulative.size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is dated after today EXPECT it not in cumulative`() {
        // Prepare
        val expected = Pair(18, Money(40_000, AMD))

        // Do
        val report = book.pace(november)
        val actual = Pair(report.cumulative.size, report.cumulative.last())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending differs from the elapsed share by 9 points EXPECT even`() {
        // Prepare
        val expected = PaceStatus.EVEN

        // Do
        val actual = envelopeBook(novemberFoodEven).pace(november).envelopes.single { it.categoryId == food }.status

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending differs from the elapsed share by 11 points EXPECT faster`() {
        // Prepare
        val expected = PaceStatus.FASTER

        // Do
        val actual = envelopeBook(novemberFoodFaster).pace(november).envelopes.single { it.categoryId == food }.status

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope spent over 90 percent EXPECT warning`() {
        // Prepare
        val expected = true

        // Do
        val actual = envelopeBook(novemberFoodWarning).pace(november).envelopes.single { it.categoryId == food }.isWarning

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope spent exactly what was in it EXPECT paid status`() {
        // Prepare
        val expected = PaceStatus.PAID

        // Do
        val actual = envelopeBook(novemberFoodPaid).pace(november).envelopes.single { it.categoryId == food }.status

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope spent exactly what was in it EXPECT no warning`() {
        // Prepare
        val expected = false

        // Do
        val actual = envelopeBook(novemberFoodPaid).pace(november).envelopes.single { it.categoryId == food }.isWarning

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has spending without allocation EXPECT no allocation status`() {
        // Prepare
        val expected = PaceStatus.NO_ALLOCATION

        // Do
        val actual = envelopeBook(novemberTaxi).pace(november).envelopes.single { it.categoryId == taxi }.status

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope pace asked EXPECT remaining allocation and days left`() {
        // Prepare
        val expected = Pair(Money(310_000, AMD), 12)

        // Do
        val detail = assertNotNull(envelopeBook(novemberFoodEven).envelopePace(food, november))
        val actual = Pair(detail.remaining, detail.daysLeft)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget has no start month EXPECT no envelope pace`() {
        // Prepare
        val expected = null

        // Do
        val actual = AnalyticsBook.build(baseInput.copy(budgetStartMonth = null)).envelopePace(food, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has a carryover EXPECT the budget is what was in it and remaining is its available`() {
        // Prepare: 900 000 left from october, 1 000 000 allocated in november, 40 000 spent
        val expected = Pair(Money(1_900_000, AMD), Money(1_860_000, AMD))

        // Do
        val detail = assertNotNull(carryoverBook.envelopePace(food, november))
        val actual = Pair(detail.budget, detail.remaining)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has a carryover EXPECT the spent ratio is of what was in it`() {
        // Prepare
        val expected = 40_000.0 / 1_900_000

        // Do
        val actual = carryoverBook.pace(november).envelopes.single { it.categoryId == food }.spentRatio

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending has no category EXPECT it as the month uncategorized spending`() {
        // Prepare
        val expected = Money(30_000, AMD)

        // Do
        val actual = envelopeBook(novemberFoodEven, novemberUncategorized).pace(november).uncategorizedSpent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending has no category EXPECT no envelope row for it`() {
        // Prepare
        val expected = listOf(food)

        // Do
        val actual = envelopeBook(novemberFoodEven, novemberUncategorized).pace(november).envelopes.map { it.categoryId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 18th of november compared with a year ago EXPECT that november up to the 18th and its date`() {
        // Prepare
        val expected = Triple(Money(65_000, AMD), LocalDate(2025, 11, 18), Money(-25_000, AMD))

        // Do
        val report = yearBook.pace(november, PaceBase.YEAR_AGO)
        val actual = Triple(report.baseThroughDay, report.baseDate, report.delta?.diff)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope compared with a year ago EXPECT its own spending of that month`() {
        // Prepare
        val expected = Pair(Money(65_000, AMD), Money(155_000, AMD))

        // Do
        val detail = yearBook.envelopePace(food, november, PaceBase.YEAR_AGO)
        val actual = Pair(detail?.baseThroughDay, detail?.baseCumulative?.last())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN history does not reach a year back EXPECT no base and no difference`() {
        // Prepare
        val expected = listOf(0, null, null, null)

        // Do
        val report = book.pace(november, PaceBase.YEAR_AGO)
        val actual = listOf(report.baseMonthsUsed, report.baseThroughDay, report.baseDate, report.delta)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 29th of february compared with a year ago EXPECT the 28th`() {
        // Prepare
        val expected = Pair(Money(10_000, AMD), LocalDate(2027, 2, 28))

        // Do
        val report = leapBook(LocalDate(2028, 2, 29)).pace(AnalyticsPeriod.Month(YearMonth(2028, 2)), PaceBase.YEAR_AGO)
        val actual = Pair(report.baseThroughDay, report.baseDate)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 27th of february compared with a leap year EXPECT nothing of its last days`() {
        // Prepare
        val expected = Pair(Money(0, AMD), LocalDate(2028, 2, 27))

        // Do
        val report = leapBook(LocalDate(2029, 2, 27)).pace(AnalyticsPeriod.Month(YearMonth(2029, 2)), PaceBase.YEAR_AGO)
        val actual = Pair(report.baseThroughDay, report.baseDate)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN ended february compared with a leap year EXPECT its 29th included as in the comparison report`() {
        // Prepare
        val expected = Pair(Money(27_000, AMD), Money(27_000, AMD))

        // Do
        val february = AnalyticsPeriod.Month(YearMonth(2029, 2))
        val ended = leapBook(LocalDate(2029, 3, 10))
        val actual = Pair(ended.pace(february, PaceBase.YEAR_AGO).baseThroughDay, ended.compare(february, ComparisonBase.YEAR_AGO).baseAmount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN ended september compared with august EXPECT the whole august with its 31st`() {
        // Prepare
        val expected = Triple(Money(99_500, AMD), LocalDate(2027, 8, 31), Money(-59_500, AMD))

        // Do
        val report = septemberBook(LocalDate(2027, 10, 7)).pace(september)
        val actual = Triple(report.baseThroughDay, report.baseDate, report.delta?.diff)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 30th of september is today EXPECT the whole august as after the end of the month`() {
        // Prepare
        val ended = septemberBook(LocalDate(2027, 10, 7)).pace(september)
        val expected = listOf(ended.baseThroughDay, ended.baseDate, ended.delta, ended.through)

        // Do
        val report = septemberBook(LocalDate(2027, 9, 30)).pace(september)
        val actual = listOf(report.baseThroughDay, report.baseDate, report.delta, report.through)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 29th of september is today EXPECT august up to the 29th`() {
        // Prepare
        val expected = Pair(Money(30_000, AMD), LocalDate(2027, 8, 29))

        // Do
        val report = septemberBook(LocalDate(2027, 9, 29)).pace(september)
        val actual = Pair(report.baseThroughDay, report.baseDate)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN ended month compared with any base EXPECT the sum of the comparison report`() {
        // Prepare
        val book = septemberBook(LocalDate(2027, 10, 7))
        val expected = listOf(Money(99_500, AMD), Money(40_167, AMD), Money(2_000, AMD)).map { it to it }

        // Do
        val actual = listOf(
            PaceBase.PREVIOUS_MONTH to ComparisonBase.PREVIOUS,
            PaceBase.AVERAGE_3 to ComparisonBase.AVERAGE_3,
            PaceBase.YEAR_AGO to ComparisonBase.YEAR_AGO,
        ).map { (pace, compare) -> book.pace(september, pace).baseThroughDay to book.compare(september, compare).baseAmount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is shorter than the base EXPECT the base line to end with the whole base month`() {
        // Prepare
        val expected = Triple(30, Money(30_000, AMD), Money(99_500, AMD))

        // Do
        val line = septemberBook(LocalDate(2027, 9, 18)).pace(september).baseCumulative
        val actual = Triple(line.size, line[28], line.last())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope of an ended month compared EXPECT its whole base month`() {
        // Prepare
        val expected = Pair(Money(99_000, AMD), Money(99_000, AMD))

        // Do
        val detail = septemberBook(LocalDate(2027, 10, 7)).envelopePace(food, september)
        val actual = Pair(detail?.baseThroughDay, detail?.baseCumulative?.last())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN ended february compared with january EXPECT the whole january in a common and in a leap year`() {
        // Prepare
        val expected = listOf(2027, 2028).map { Pair(Money(321_000, AMD), LocalDate(it, 1, 31)) }

        // Do
        val actual = listOf(2027, 2028).map { year ->
            val report = winterBook(year, LocalDate(year, 3, 10)).pace(AnalyticsPeriod.Month(YearMonth(year, 2)))
            Pair(report.baseThroughDay, report.baseDate)
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 28th of february is today EXPECT the whole january only when it is the last day`() {
        // Prepare
        val expected = listOf(Money(321_000, AMD), Money(1_000, AMD))

        // Do
        val actual = listOf(2027, 2028).map { year ->
            winterBook(year, LocalDate(year, 2, 28)).pace(AnalyticsPeriod.Month(YearMonth(year, 2))).baseThroughDay
        }

        // Check
        assertEquals(expected, actual)
    }
}
