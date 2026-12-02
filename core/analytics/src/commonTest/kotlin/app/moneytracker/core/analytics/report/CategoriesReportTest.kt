package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AMD
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.baseInput
import app.moneytracker.core.analytics.card
import app.moneytracker.core.analytics.cafe
import app.moneytracker.core.analytics.deposit
import app.moneytracker.core.analytics.food
import app.moneytracker.core.analytics.operationTemplate
import app.moneytracker.core.analytics.taxi
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.tag.TagId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val trip = TagId(Uuid.fromLongs(0, 51))
private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))

private val augustFood = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1001)), date = LocalDate(2026, 8, 10),
    details = OperationDetails.Expense(card, 300_000, food, null),
)
private val septemberFood = augustFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1002)), date = LocalDate(2026, 9, 5), details = OperationDetails.Expense(card, 600_000, food, null),
)
private val octoberFoodOnTrip = augustFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1003)), date = LocalDate(2026, 10, 5),
    details = OperationDetails.Expense(card, 900_000, food, null), tagIds = setOf(trip),
)
private val octoberTaxiLate = augustFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1004)), date = LocalDate(2026, 10, 25), details = OperationDetails.Expense(card, 600_000, taxi, null),
)
private val octoberTaxiEarly = augustFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1009)), date = LocalDate(2026, 10, 10), details = OperationDetails.Expense(card, 600_000, taxi, null),
)
private val novemberCafeOnTrip = augustFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1005)), date = LocalDate(2026, 11, 3),
    details = OperationDetails.Expense(card, 1_200_000, cafe, null), tagIds = setOf(trip),
)
private val novemberTaxi = augustFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1006)), date = LocalDate(2026, 11, 10), details = OperationDetails.Expense(card, 400_000, taxi, null),
)
private val novemberTaxiRefund = augustFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1007)), date = LocalDate(2026, 11, 11), details = OperationDetails.Income(card, 100_000, taxi, null),
)
private val novemberToDeposit = augustFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1008)), date = LocalDate(2026, 11, 12),
    details = OperationDetails.Transfer(card, 500_000, deposit, 500_000, taxi),
)

private val sample = listOf(augustFood, septemberFood, octoberFoodOnTrip, octoberTaxiLate, novemberCafeOnTrip, novemberTaxi)
private val book = AnalyticsBook.build(baseInput.copy(operations = sample))

private val febrilyJanuary = augustFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1011)), date = LocalDate(2027, 1, 20), details = OperationDetails.Expense(card, 100_000, food, null),
)
private val februaryEarly = febrilyJanuary.copy(
    id = OperationId(Uuid.fromLongs(0, 1012)), date = LocalDate(2027, 2, 10), details = OperationDetails.Expense(card, 100_000, food, null),
)
private val februaryLast = febrilyJanuary.copy(
    id = OperationId(Uuid.fromLongs(0, 1013)), date = LocalDate(2027, 2, 28), details = OperationDetails.Expense(card, 200_000, food, null),
)
private val marchSpending = febrilyJanuary.copy(
    id = OperationId(Uuid.fromLongs(0, 1014)), date = LocalDate(2027, 3, 3), details = OperationDetails.Expense(card, 800_000, food, null),
)
private val marchBook = AnalyticsBook.build(
    baseInput.copy(operations = listOf(febrilyJanuary, februaryEarly, februaryLast, marchSpending), today = LocalDate(2027, 3, 30)),
)

private val shortHistoryBook = AnalyticsBook.build(
    baseInput.copy(operations = listOf(septemberFood, octoberFoodOnTrip, novemberTaxi)),
)

class CategoriesReportTest {
    @Test
    fun `WHEN categories reported EXPECT subcategory folded into parent with shares of the total`() {
        // Prepare
        val expected = listOf(Triple(food, 1_200_000L, 0.75), Triple(taxi, 400_000L, 0.25))

        // Do
        val actual = book.categories(november).rows.map { Triple(it.categoryId, it.amount.amountMinor, it.share) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN categories filtered by tag EXPECT both the period and the base filtered`() {
        // Prepare
        val expected = Pair(Money(1_200_000, AMD), Money(900_000, AMD))

        // Do
        val report = book.categories(november, ComparisonBase.PREVIOUS, trip)
        val actual = Pair(report.total, report.baseTotal)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 18th of november compared with october EXPECT base up to the 18th of october`() {
        // Prepare
        val expected = Money(900_000, AMD)

        // Do
        val actual = book.categories(november).baseTotal

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 30th of march compared with february EXPECT whole february as base`() {
        // Prepare
        val expected = Money(300_000, AMD)

        // Do
        val actual = marchBook.categories(AnalyticsPeriod.Month(YearMonth(2027, 3))).baseTotal

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN history is two months and average of three asked EXPECT base not available`() {
        // Prepare
        val expected = Triple(false, null, null)

        // Do
        val report = shortHistoryBook.categories(november, ComparisonBase.AVERAGE_3)
        val actual = Triple(report.baseAvailable, report.baseTotal, report.totalDelta)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category has nothing in the base EXPECT its delta new`() {
        // Prepare
        val expected = true

        // Do
        val actual = book.categories(november).rows.first { it.categoryId == taxi }.delta?.isNew

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN refund and savings transfer under a category EXPECT refund subtracted and transfer counted`() {
        // Prepare
        val expected = 400_000L - 100_000L + 500_000L

        // Do
        val withExtras = AnalyticsBook.build(baseInput.copy(operations = sample + novemberTaxiRefund + novemberToDeposit))
        val actual = withExtras.categories(november).rows.first { it.categoryId == taxi }.amount.amountMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category fell to zero EXPECT it listed last with minus hundred percent`() {
        // Prepare
        val expected = Pair(listOf(food, taxi), -1.0)

        // Do
        val gone = AnalyticsBook.build(baseInput.copy(operations = listOf(augustFood, octoberTaxiEarly, novemberCafeOnTrip)))
            .categories(november)
        val actual = Pair(gone.rows.map { it.categoryId }, gone.rows.last().delta?.ratio)

        // Check
        assertEquals(expected, actual)
    }
}
