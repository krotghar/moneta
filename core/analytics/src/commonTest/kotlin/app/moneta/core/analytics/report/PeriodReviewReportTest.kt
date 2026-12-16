package app.moneta.core.analytics.report

import app.moneta.core.analytics.AMD
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.baseInput
import app.moneta.core.analytics.card
import app.moneta.core.analytics.deposit
import app.moneta.core.analytics.food
import app.moneta.core.analytics.operationTemplate
import app.moneta.core.analytics.salary
import app.moneta.core.analytics.taxi
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.uuid.Uuid

private val september = AnalyticsPeriod.Month(YearMonth(2026, 9))
private val october = AnalyticsPeriod.Month(YearMonth(2026, 10))
private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))
private val year2026 = AnalyticsPeriod.Year(2026)

private val sepSalary = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1701)), date = LocalDate(2026, 9, 1), details = OperationDetails.Income(card, 2_000_000, salary, null),
)
private val sepFood = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1702)), date = LocalDate(2026, 9, 10), details = OperationDetails.Expense(card, 400_000, food, null),
)
private val octSalary = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1703)), date = LocalDate(2026, 10, 1), details = OperationDetails.Income(card, 5_000_000, salary, null),
)
private val octFood = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1704)), date = LocalDate(2026, 10, 5), details = OperationDetails.Expense(card, 300_000, food, null),
)
private val octTaxi = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1705)), date = LocalDate(2026, 10, 10), details = OperationDetails.Expense(card, 1_000_000, taxi, null),
)
private val octSavings = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1706)), date = LocalDate(2026, 10, 20),
    details = OperationDetails.Transfer(card, 9_000_000, deposit, 9_000_000, null),
)
private val octLate = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1707)), date = LocalDate(2026, 10, 25), details = OperationDetails.Expense(card, 700_000, food, null),
)
private val novSalary = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1708)), date = LocalDate(2026, 11, 2), details = OperationDetails.Income(card, 4_000_000, salary, null),
)
private val novFood = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1709)), date = LocalDate(2026, 11, 5), details = OperationDetails.Expense(card, 800_000, food, null),
)
private val novTaxi = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1710)), date = LocalDate(2026, 11, 6), details = OperationDetails.Expense(card, 300_000, taxi, null),
)
private val novTaxiBig = novTaxi.copy(
    id = OperationId(Uuid.fromLongs(0, 1711)), details = OperationDetails.Expense(card, 800_000, taxi, null),
)
private val dayA = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1721)), date = LocalDate(2026, 11, 3), details = OperationDetails.Expense(card, 500_000, food, null),
)
private val dayB = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1722)), date = LocalDate(2026, 11, 4), details = OperationDetails.Expense(card, 900_000, taxi, null),
)
private val dayBRefund = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1723)), date = LocalDate(2026, 11, 4), details = OperationDetails.Income(card, 500_000, taxi, null),
)
private val daySavings = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1724)), date = LocalDate(2026, 11, 5),
    details = OperationDetails.Transfer(card, 5_000_000, deposit, 5_000_000, null),
)
private val dayC = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1725)), date = LocalDate(2026, 11, 6), details = OperationDetails.Expense(card, 500_000, food, null),
)
private val augSalary = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1731)), date = LocalDate(2026, 8, 1), details = OperationDetails.Income(card, 1_000_000, salary, null),
)
private val augFood = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1732)), date = LocalDate(2026, 8, 5), details = OperationDetails.Expense(card, 800_000, food, null),
)
private val sepSalaryEven = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1733)), date = LocalDate(2026, 9, 1), details = OperationDetails.Income(card, 1_000_000, salary, null),
)
private val sepFoodEven = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1734)), date = LocalDate(2026, 9, 5), details = OperationDetails.Expense(card, 700_000, food, null),
)
private val octSalaryEven = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1735)), date = LocalDate(2026, 10, 1), details = OperationDetails.Income(card, 1_000_000, salary, null),
)
private val octFoodEven = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1736)), date = LocalDate(2026, 10, 5), details = OperationDetails.Expense(card, 200_000, food, null),
)
private val novSalaryEven = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1737)), date = LocalDate(2026, 11, 2), details = OperationDetails.Income(card, 1_000_000, salary, null),
)
private val lastYearFood = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1741)), date = LocalDate(2025, 1, 10), details = OperationDetails.Expense(card, 100_000, food, null),
)
private val lastYearSalary = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1742)), date = LocalDate(2025, 4, 1), details = OperationDetails.Income(card, 1_000_000, salary, null),
)
private val lastYearDecember = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1743)), date = LocalDate(2025, 12, 20), details = OperationDetails.Expense(card, 200_000, food, null),
)
private val thisYearFood = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1744)), date = LocalDate(2026, 3, 5), details = OperationDetails.Expense(card, 500_000, food, null),
)

private val augFirst = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1751)), date = LocalDate(2026, 8, 10), details = OperationDetails.Expense(card, 100_000, food, null),
)
private val sepSavings = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1752)), date = LocalDate(2026, 9, 15),
    details = OperationDetails.Transfer(card, 5_000_000, deposit, 5_000_000, null),
)
private val novSavings = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1753)), date = LocalDate(2026, 11, 10),
    details = OperationDetails.Transfer(card, 9_000_000, deposit, 9_000_000, null),
)
private val augFoodLoss = augFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1754)), details = OperationDetails.Expense(card, 1_500_000, food, null),
)
private val sepFoodLoss = sepFoodEven.copy(
    id = OperationId(Uuid.fromLongs(0, 1755)), details = OperationDetails.Expense(card, 1_300_000, food, null),
)
private val octFoodLoss = octFoodEven.copy(
    id = OperationId(Uuid.fromLongs(0, 1756)), details = OperationDetails.Expense(card, 1_100_000, food, null),
)

private val augLateSalary = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1761)), date = LocalDate(2026, 8, 25), details = OperationDetails.Income(card, 1_000_000, salary, null),
)
private val augLateFood = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1762)), date = LocalDate(2026, 8, 26), details = OperationDetails.Expense(card, 50_000, food, null),
)
private val netflixAugust = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1763)), date = LocalDate(2026, 8, 10),
    details = OperationDetails.Expense(card, 1_000_000, food, null), comment = "netflix",
)
private val netflixSeptember = netflixAugust.copy(id = OperationId(Uuid.fromLongs(0, 1764)), date = LocalDate(2026, 9, 10))
private val netflixOctober = netflixAugust.copy(id = OperationId(Uuid.fromLongs(0, 1765)), date = LocalDate(2026, 10, 10))
private val netflixNovember = netflixAugust.copy(
    id = OperationId(Uuid.fromLongs(0, 1766)), date = LocalDate(2026, 11, 10),
    details = OperationDetails.Expense(card, 1_100_000, food, null),
)

private val plainAugust = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1771)), date = LocalDate(2026, 8, 10),
    details = OperationDetails.Expense(card, 1_000_000, null, null), comment = "plain",
)
private val plainSeptember = plainAugust.copy(id = OperationId(Uuid.fromLongs(0, 1772)), date = LocalDate(2026, 9, 10))
private val plainOctober = plainAugust.copy(id = OperationId(Uuid.fromLongs(0, 1773)), date = LocalDate(2026, 10, 10))
private val plainNovember = plainAugust.copy(
    id = OperationId(Uuid.fromLongs(0, 1774)), date = LocalDate(2026, 11, 10),
    details = OperationDetails.Expense(card, 1_100_000, null, null),
)
private val octoberSavings = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1775)), date = LocalDate(2026, 10, 5),
    details = OperationDetails.Transfer(card, 5_000_000, deposit, 5_000_000, null),
)

private val mainOperations = listOf(
    sepSalary, sepFood, octSalary, octFood, octTaxi, octSavings, octLate, novSalary, novFood, novTaxi,
)
private val mainBook = AnalyticsBook.build(baseInput.copy(operations = mainOperations))

class PeriodReviewReportTest {
    @Test
    fun `WHEN ended month has a base EXPECT the previous month and the deltas of its totals`() {
        // Prepare
        val expected = listOf(
            AnalyticsPeriod.Month(YearMonth(2026, 9)),
            IncomeExpense(Money(2_000_000, AMD), Money(400_000, AMD), Money(0, AMD), Money(1_600_000, AMD), 1_600_000.0 / 2_000_000),
            Delta(Money(2_000_000, AMD), Money(5_000_000, AMD), Money(3_000_000, AMD), 3_000_000.0 / 2_000_000, false),
            Delta(Money(400_000, AMD), Money(2_000_000, AMD), Money(1_600_000, AMD), 1_600_000.0 / 400_000, false),
            Delta(Money(1_600_000, AMD), Money(3_000_000, AMD), Money(1_400_000, AMD), 1_400_000.0 / 1_600_000, false),
        )

        // Do
        val review = mainBook.periodReview(october)
        val actual = listOf(review.base, review.baseTotals, review.income, review.expense, review.savings)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month has not ended EXPECT the base up to the same day`() {
        // Prepare
        val expected = listOf(
            october,
            IncomeExpense(Money(5_000_000, AMD), Money(1_300_000, AMD), Money(0, AMD), Money(3_700_000, AMD), 3_700_000.0 / 5_000_000),
        )

        // Do
        val review = mainBook.periodReview(november)
        val actual = listOf(review.base, review.baseTotals)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is the first of the history EXPECT no base, no deltas and no category changes`() {
        // Prepare
        val expected = listOf<String?>(null, null, null, null, null, null, null)

        // Do
        val review = mainBook.periodReview(september)
        val actual = listOf(review.base, review.baseTotals, review.income, review.expense, review.savings, review.rising, review.falling)
            .map { it?.toString() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is the first of the history EXPECT its biggest category`() {
        // Prepare
        val expected = CategoryShare(food, Money(400_000, AMD), 1.0, 1, null)

        // Do
        val actual = mainBook.periodReview(september).largest

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month has no operations in a non-empty book EXPECT no flows, no record day and every day without spending`() {
        // Prepare
        val expected = Triple(false, null, 31)

        // Do
        val review = AnalyticsBook.build(baseInput.copy(operations = listOf(sepFood, novFood))).periodReview(october)
        val actual = Triple(review.hasFlows, review.records.maxDay, review.records.noSpendDays)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month has no income EXPECT no savings rate`() {
        // Prepare
        val expected: Double? = null

        // Do
        val actual = AnalyticsBook.build(baseInput.copy(operations = listOf(sepFood))).periodReview(september).totals.savingsRate

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN categories changed EXPECT the first of the grown and of the fallen ones`() {
        // Prepare
        val expected = Pair(
            CategoryDelta(food, Delta(Money(300_000, AMD), Money(800_000, AMD), Money(500_000, AMD), 500_000.0 / 300_000, false), null),
            CategoryDelta(taxi, Delta(Money(1_000_000, AMD), Money(300_000, AMD), Money(-700_000, AMD), -700_000.0 / 1_000_000, false), null),
        )

        // Do
        val review = mainBook.periodReview(november)
        val actual = Pair(review.rising, review.falling)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category appeared EXPECT it as rising with the new-category hint`() {
        // Prepare
        val expected = CategoryDelta(taxi, Delta(Money(0, AMD), Money(800_000, AMD), Money(800_000, AMD), null, true), DeltaHint.NewCategory)

        // Do
        val actual = AnalyticsBook.build(baseInput.copy(operations = listOf(octFood, novTaxiBig))).periodReview(november).rising

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer into savings is the biggest outflow EXPECT the biggest expense without it`() {
        // Prepare
        val expected = octTaxi.id

        // Do
        val actual = mainBook.periodReview(october).biggestExpense?.flow?.operationId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN day has a refund and another has a transfer into savings EXPECT the record day without them`() {
        // Prepare
        val expected = DayAmount(LocalDate(2026, 11, 3), Money(500_000, AMD))

        // Do
        val book = AnalyticsBook.build(baseInput.copy(operations = listOf(dayA, dayB, dayBRefund, daySavings)))
        val actual = book.periodReview(november).records.maxDay

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two days spent the same EXPECT the earlier one as the record day`() {
        // Prepare
        val expected = DayAmount(LocalDate(2026, 11, 3), Money(500_000, AMD))

        // Do
        val actual = AnalyticsBook.build(baseInput.copy(operations = listOf(dayC, dayA))).periodReview(november).records.maxDay

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year has not ended EXPECT the biggest, the cheapest and the best savings months of the history`() {
        // Prepare
        val expected = Triple(YearMonth(2026, 10), YearMonth(2026, 9), YearMonth(2026, 9))

        // Do
        val records = mainBook.periodReview(year2026).records
        val actual = Triple(records.maxMonth?.month, records.minMonth?.month, records.bestSavingsMonth?.month)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year has not ended EXPECT the base of the last year up to the same day`() {
        // Prepare
        val expected = Pair(
            AnalyticsPeriod.Year(2025),
            IncomeExpense(Money(1_000_000, AMD), Money(100_000, AMD), Money(0, AMD), Money(900_000, AMD), 900_000.0 / 1_000_000),
        )

        // Do
        val book = AnalyticsBook.build(baseInput.copy(operations = listOf(lastYearFood, lastYearSalary, lastYearDecember, thisYearFood)))
        val review = book.periodReview(year2026)
        val actual = Pair(review.base, review.baseTotals)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN ended month has the best savings rate of the last months EXPECT the number of months it is best of`() {
        // Prepare
        val expected: Int? = 3

        // Do
        val operations = listOf(augSalary, augFood, sepSalaryEven, sepFoodEven, octSalaryEven, octFoodEven)
        val actual = AnalyticsBook.build(baseInput.copy(operations = operations)).periodReview(october).records.bestSavingsOfMonths

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month has spending days, an income day, a savings day and a refunded day EXPECT flows and days without spending from the first day of the history`() {
        // Prepare
        val expected = Triple(true, 15, 17)

        // Do
        val book = AnalyticsBook.build(baseInput.copy(operations = listOf(novSalary, dayA, dayB, dayBRefund, daySavings)))
        val review = book.periodReview(november)
        val actual = Triple(review.hasFlows, review.records.noSpendDays, review.records.elapsedDays)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year began before the history EXPECT days without spending counted from the history start`() {
        // Prepare
        val expected = Pair(73, 79)

        // Do
        val records = mainBook.periodReview(year2026).records
        val actual = Pair(records.noSpendDays, records.elapsedDays)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN first month of the history is not whole EXPECT it is not the cheapest month`() {
        // Prepare
        val expected = YearMonth(2026, 9)

        // Do
        val book = AnalyticsBook.build(baseInput.copy(operations = listOf(augFirst, sepFood, octFood, octTaxi)))
        val actual = book.periodReview(year2026).records.minMonth?.month

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN best savings rate is negative EXPECT it is not the best of the months`() {
        // Prepare
        val expected: Int? = null

        // Do
        val operations = listOf(augSalary, augFoodLoss, sepSalaryEven, sepFoodLoss, octSalaryEven, octFoodLoss)
        val actual = AnalyticsBook.build(baseInput.copy(operations = operations)).periodReview(october).records.bestSavingsOfMonths

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer into savings is the biggest growth EXPECT the biggest growth among spending categories`() {
        // Prepare
        val expected = CategoryDelta(taxi, Delta(Money(0, AMD), Money(800_000, AMD), Money(800_000, AMD), null, true), DeltaHint.NewCategory)

        // Do
        val book = AnalyticsBook.build(baseInput.copy(operations = listOf(octFood, novTaxiBig, novSavings)))
        val actual = book.periodReview(november).rising

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month has a transfer into savings and no base EXPECT the biggest spending category without it`() {
        // Prepare
        val expected = CategoryShare(food, Money(400_000, AMD), 1.0, 1, null)

        // Do
        val actual = AnalyticsBook.build(baseInput.copy(operations = listOf(sepFood, sepSavings))).periodReview(september).largest

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN first month of the history is not whole EXPECT it is not the best savings month of the year`() {
        // Prepare
        val expected = YearMonth(2026, 10)

        // Do
        val operations = listOf(augLateSalary, augLateFood, sepSalaryEven, sepFoodEven, octSalaryEven, octFoodEven)
        val actual = AnalyticsBook.build(baseInput.copy(operations = operations)).periodReview(year2026).records.bestSavingsMonth?.month

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two full months are in the history EXPECT two months in the average`() {
        // Prepare
        val expected = 2

        // Do
        val actual = mainBook.periodReview(november).averageMonths

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subscription of the growing category rose in the period EXPECT it as rising with the price increase hint`() {
        // Prepare
        val operations = listOf(netflixAugust, netflixSeptember, netflixOctober, netflixNovember)
        val book = AnalyticsBook.build(baseInput.copy(operations = operations))
        val expected = CategoryDelta(
            food,
            Delta(Money(1_000_000, AMD), Money(1_100_000, AMD), Money(100_000, AMD), 0.1, false),
            DeltaHint.PriceIncrease(book.recurring().patterns.single().key, LocalDate(2026, 11, 10)),
        )

        // Do
        val actual = book.periodReview(november).rising

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN uncategorized subscription rose and the base had a transfer into savings without category EXPECT it as rising with the price increase hint`() {
        // Prepare
        val operations = listOf(plainAugust, plainSeptember, plainOctober, plainNovember, octoberSavings)
        val book = AnalyticsBook.build(baseInput.copy(operations = operations))
        val expected = CategoryDelta(
            CategoryId.UNCATEGORIZED,
            Delta(Money(1_000_000, AMD), Money(1_100_000, AMD), Money(100_000, AMD), 0.1, false),
            DeltaHint.PriceIncrease(book.recurring().patterns.single().key, LocalDate(2026, 11, 10)),
        )

        // Do
        val actual = book.periodReview(november).rising

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN period is a quarter EXPECT IllegalArgumentException`() {
        // Prepare
        val quarter = AnalyticsPeriod.Quarter(2026, 3)

        // Do / Check
        assertFailsWith<IllegalArgumentException> { mainBook.periodReview(quarter) }
    }
}
