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
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))

private val octoberFood = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1501)), date = LocalDate(2026, 10, 5), details = OperationDetails.Expense(card, 300_000, food, null),
)
private val octoberTaxi = octoberFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1502)), date = LocalDate(2026, 10, 10), details = OperationDetails.Expense(card, 1_000_000, taxi, null),
)
private val octoberTaxiSmall = octoberFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1503)), date = LocalDate(2026, 10, 11), details = OperationDetails.Expense(card, 100_000, taxi, null),
)
private val novemberFood = octoberFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1504)), date = LocalDate(2026, 11, 5), details = OperationDetails.Expense(card, 800_000, food, null),
)
private val novemberTaxi = octoberFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1505)), date = LocalDate(2026, 11, 6), details = OperationDetails.Expense(card, 300_000, taxi, null),
)
private val novemberTaxiNearBase = octoberFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1506)), date = LocalDate(2026, 11, 7), details = OperationDetails.Expense(card, 149_999, taxi, null),
)
private val novemberTaxiOnThreshold = novemberTaxiNearBase.copy(
    id = OperationId(Uuid.fromLongs(0, 1507)), details = OperationDetails.Expense(card, 150_000, taxi, null),
)
private val decemberLastYear = octoberFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1508)), date = LocalDate(2025, 12, 10),
)

private val operations = listOf(octoberFood, octoberTaxi, novemberFood, novemberTaxi)

class CompareReportTest {
    @Test
    fun `WHEN categories changed EXPECT growth and decline split by sign and sorted by size`() {
        // Prepare
        val expected = Pair(listOf(food), listOf(taxi))

        // Do
        val report = AnalyticsBook.build(baseInput.copy(operations = operations)).compare(november)
        val actual = Pair(report.increased.map { it.categoryId }, report.decreased.map { it.categoryId })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category moved by less than the threshold EXPECT it not shown`() {
        // Prepare
        val expected = emptyList<CategoryDelta>()

        // Do
        val book = AnalyticsBook.build(baseInput.copy(operations = listOf(octoberTaxiSmall, novemberTaxiNearBase)))
        val report = book.compare(november)
        val actual = report.increased + report.decreased

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category moved by exactly the threshold EXPECT it shown`() {
        // Prepare
        val expected = listOf(taxi)

        // Do
        val book = AnalyticsBook.build(baseInput.copy(operations = listOf(octoberTaxiSmall, novemberTaxiOnThreshold)))
        val actual = book.compare(november).increased.map { it.categoryId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category has no spending in the base EXPECT new category hint`() {
        // Prepare
        val expected = DeltaHint.NewCategory

        // Do
        val book = AnalyticsBook.build(baseInput.copy(operations = listOf(octoberFood, novemberFood, novemberTaxi)))
        val actual = book.compare(november).increased.first { it.categoryId == taxi }.hint

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN history is eleven months and year ago asked EXPECT base not available`() {
        // Prepare
        val expected = Triple(false, null, emptyList<CategoryDelta>())

        // Do
        val book = AnalyticsBook.build(baseInput.copy(operations = listOf(decemberLastYear, novemberFood)))
        val report = book.compare(november, ComparisonBase.YEAR_AGO)
        val actual = Triple(report.baseAvailable, report.baseAmount, report.increased)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN compared EXPECT total delta of the whole period`() {
        // Prepare
        val expected = Pair(Money(1_100_000, AMD), Money(1_300_000, AMD))

        // Do
        val report = AnalyticsBook.build(baseInput.copy(operations = operations)).compare(november)
        val actual = Pair(report.current, report.baseAmount)

        // Check
        assertEquals(expected, actual)
    }
}

private val netflixAugust = octoberFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1521)), date = LocalDate(2026, 8, 10),
    details = OperationDetails.Expense(card, 1_000_000, food, null), comment = "netflix",
)
private val netflixSeptember = netflixAugust.copy(id = OperationId(Uuid.fromLongs(0, 1522)), date = LocalDate(2026, 9, 10))
private val netflixOctober = netflixAugust.copy(id = OperationId(Uuid.fromLongs(0, 1523)), date = LocalDate(2026, 10, 10))
private val netflixNovember = netflixAugust.copy(
    id = OperationId(Uuid.fromLongs(0, 1524)), date = LocalDate(2026, 11, 10),
    details = OperationDetails.Expense(card, 1_100_000, food, null),
)

private val octoberBigFood = octoberFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1525)), date = LocalDate(2026, 10, 6), details = OperationDetails.Expense(card, 5_000_000, food, null),
)

class CompareReportPriceHintTest {
    @Test
    fun `WHEN subscription of the category rose in the period EXPECT price increase hint`() {
        // Prepare
        val book = AnalyticsBook.build(
            baseInput.copy(operations = listOf(netflixAugust, netflixSeptember, netflixOctober, netflixNovember)),
        )
        val expected = DeltaHint.PriceIncrease(book.recurring().patterns.single().key, LocalDate(2026, 11, 10))

        // Do
        val actual = book.compare(november).increased.single().hint

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category with a rising subscription fell overall EXPECT no price increase hint`() {
        // Prepare
        val expected = null

        // Do
        val book = AnalyticsBook.build(
            baseInput.copy(operations = listOf(netflixAugust, netflixSeptember, netflixOctober, netflixNovember, octoberBigFood)),
        )
        val actual = book.compare(november).decreased.single().hint

        // Check
        assertEquals(expected, actual)
    }
}
