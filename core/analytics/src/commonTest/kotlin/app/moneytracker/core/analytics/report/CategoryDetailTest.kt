package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AMD
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.baseInput
import app.moneytracker.core.analytics.cafe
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

private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))

private val augustFood = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1101)), date = LocalDate(2026, 8, 3), details = OperationDetails.Expense(card, 300_000, food, null),
)
private val septemberFood = augustFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1102)), date = LocalDate(2026, 9, 3), details = OperationDetails.Expense(card, 600_000, food, null),
)
private val octoberFood = augustFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1103)), date = LocalDate(2026, 10, 3), details = OperationDetails.Expense(card, 900_000, food, null),
)
private val novemberCafe = augustFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1104)), date = LocalDate(2026, 11, 3), details = OperationDetails.Expense(card, 1_200_000, cafe, null),
)
private val novemberFood = augustFood.copy(
    id = OperationId(Uuid.fromLongs(0, 1105)), date = LocalDate(2026, 11, 4), details = OperationDetails.Expense(card, 200_000, food, null),
)

private val book = AnalyticsBook.build(
    baseInput.copy(operations = listOf(augustFood, septemberFood, octoberFood, novemberCafe, novemberFood)),
)
private val shortBook = AnalyticsBook.build(baseInput.copy(operations = listOf(septemberFood, octoberFood, novemberCafe)))

class CategoryDetailTest {
    @Test
    fun `WHEN category detailed EXPECT twelve months with zeros and the current one partial`() {
        // Prepare
        val expected = listOf(
            Triple(YearMonth(2025, 12), 0L, false),
            Triple(YearMonth(2026, 8), 300_000L, false),
            Triple(YearMonth(2026, 11), 1_400_000L, true),
        )

        // Do
        val months = book.category(food, november).months
        val actual = listOf(months.first(), months[8], months.last()).map { Triple(it.month, it.amount.amountMinor, it.isPartial) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category detailed EXPECT three month average without the current month`() {
        // Prepare
        val expected = Money(600_000, AMD)

        // Do
        val actual = book.category(food, november).average3

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN history is shorter than three months EXPECT no average`() {
        // Prepare
        val expected = null

        // Do
        val actual = shortBook.category(food, november).average3

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category detailed EXPECT parent itself marked among subcategories`() {
        // Prepare
        val expected = listOf(Triple(cafe, false, 1_200_000L), Triple(food, true, 200_000L))

        // Do
        val actual = book.category(food, november).subcategories.map { Triple(it.categoryId, it.isParentItself, it.amount.amountMinor) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category detailed against average of three EXPECT delta from that average`() {
        // Prepare
        val expected = Pair(Money(600_000, AMD), Money(800_000, AMD))

        // Do
        val delta = book.category(food, november).delta
        val actual = Pair(delta?.base, delta?.diff)

        // Check
        assertEquals(expected, actual)
    }
}
