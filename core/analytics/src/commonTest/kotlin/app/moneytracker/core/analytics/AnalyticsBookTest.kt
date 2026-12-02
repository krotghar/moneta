package app.moneytracker.core.analytics

import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.tag.TagId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val trip = TagId(Uuid.fromLongs(0, 51))
private val november = YearMonth(2026, 11)

private val augustExpense = Operation(
    OperationId(Uuid.fromLongs(0, 801)), LocalDate(2026, 8, 20), OperationDetails.Expense(card, 1_000, taxi, null),
    null, emptySet(), null, null, null, meta,
)
private val novemberCafe = augustExpense.copy(
    id = OperationId(Uuid.fromLongs(0, 802)), date = LocalDate(2026, 11, 5),
    details = OperationDetails.Expense(card, 3_000, cafe, null), tagIds = setOf(trip),
)
private val novemberFood = augustExpense.copy(
    id = OperationId(Uuid.fromLongs(0, 803)), date = LocalDate(2026, 11, 14), details = OperationDetails.Expense(card, 2_000, food, null),
)
private val novemberSalary = augustExpense.copy(
    id = OperationId(Uuid.fromLongs(0, 804)), date = LocalDate(2026, 11, 8), details = OperationDetails.Income(card, 50_000, salary, null),
)
private val novemberToDeposit = augustExpense.copy(
    id = OperationId(Uuid.fromLongs(0, 805)), date = LocalDate(2026, 11, 9), details = OperationDetails.Transfer(card, 7_000, deposit, 7_000, null),
)
private val novemberFromDeposit = augustExpense.copy(
    id = OperationId(Uuid.fromLongs(0, 806)), date = LocalDate(2026, 11, 10), details = OperationDetails.Transfer(deposit, 9_000, card, 9_000, null),
)

private val bookInput = baseInput.copy(
    operations = listOf(augustExpense, novemberCafe, novemberFood, novemberSalary, novemberToDeposit, novemberFromDeposit),
)
private val book = AnalyticsBook.build(bookInput)

class AnalyticsBookTest {
    @Test
    fun `WHEN history starts in august EXPECT three full months before november`() {
        // Prepare
        val expected = 3

        // Do
        val actual = book.fullMonthsOfHistory

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN book has no operations EXPECT empty book without history`() {
        // Prepare
        val expected = Triple(true, null, 0)

        // Do
        val empty = AnalyticsBook.build(baseInput)
        val actual = Triple(empty.isEmpty, empty.historyStart, empty.fullMonthsOfHistory)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money brought back from savings EXPECT it is not income and lowers net savings`() {
        // Prepare
        val expected = Pair(50_000L, -2_000L)

        // Do
        val agg = book.byMonth.getValue(november)
        val actual = Pair(agg.income, agg.savingsNet)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN whole month spending asked EXPECT net expense by top category`() {
        // Prepare
        val expected = mapOf(food to 5_000L, CategoryId.UNCATEGORIZED to 7_000L)

        // Do
        val actual = book.spend(LocalDate(2026, 11, 1), LocalDate(2026, 11, 30), null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending asked for part of a month EXPECT only flows of those days`() {
        // Prepare
        val expected = mapOf(food to 3_000L)

        // Do
        val actual = book.spend(LocalDate(2026, 11, 1), LocalDate(2026, 11, 10), trip)

        // Check
        assertEquals(expected, actual)
    }
}
