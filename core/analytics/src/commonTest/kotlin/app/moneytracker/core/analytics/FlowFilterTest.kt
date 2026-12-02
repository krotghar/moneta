package app.moneytracker.core.analytics

import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.payee.PayeeId
import app.moneytracker.core.model.tag.TagId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val trip = TagId(Uuid.fromLongs(0, 51))
private val novemberPeriod = AnalyticsPeriod.Month(YearMonth(2026, 11))

private val cafeOnTrip = Operation(
    OperationId(Uuid.fromLongs(0, 601)), LocalDate(2026, 11, 5), OperationDetails.Expense(card, 3_000, cafe, null),
    null, setOf(trip), null, null, null, meta,
)
private val foodAtHome = cafeOnTrip.copy(
    id = OperationId(Uuid.fromLongs(0, 602)), date = LocalDate(2026, 11, 6),
    details = OperationDetails.Expense(card, 2_000, food, null), tagIds = emptySet(),
)
private val taxiOnTripDay = cafeOnTrip.copy(
    id = OperationId(Uuid.fromLongs(0, 603)), details = OperationDetails.Expense(card, 1_000, taxi, null), tagIds = emptySet(),
)
private val foodRefund = cafeOnTrip.copy(
    id = OperationId(Uuid.fromLongs(0, 604)), date = LocalDate(2026, 11, 7),
    details = OperationDetails.Income(card, 500, food, null), tagIds = emptySet(),
)
private val salaryIncome = cafeOnTrip.copy(
    id = OperationId(Uuid.fromLongs(0, 605)), date = LocalDate(2026, 11, 8),
    details = OperationDetails.Income(card, 50_000, salary, null), tagIds = emptySet(),
)
private val octoberExpense = cafeOnTrip.copy(
    id = OperationId(Uuid.fromLongs(0, 606)), date = LocalDate(2026, 10, 30), tagIds = emptySet(),
)

private val shop = PayeeId(Uuid.fromLongs(0, 61))
private val foodAtShop = cafeOnTrip.copy(
    id = OperationId(Uuid.fromLongs(0, 607)), date = LocalDate(2026, 11, 9),
    details = OperationDetails.Expense(card, 4_000, food, shop), tagIds = emptySet(),
)
private val savingsReturn = cafeOnTrip.copy(
    id = OperationId(Uuid.fromLongs(0, 608)), date = LocalDate(2026, 11, 9),
    details = OperationDetails.Transfer(deposit, 7_000, card, 7_000, null), tagIds = emptySet(),
)

private val book = AnalyticsBook.build(
    baseInput.copy(
        operations = listOf(cafeOnTrip, foodAtHome, taxiOnTripDay, foodRefund, salaryIncome, octoberExpense, foodAtShop, savingsReturn),
    ),
)

class FlowFilterTest {
    @Test
    fun `WHEN flows filtered by tag EXPECT only tagged ones`() {
        // Prepare
        val expected = listOf(cafeOnTrip.id)

        // Do
        val actual = book.flows(AnalyticsFlowFilter(novemberPeriod, tagId = trip)).flows.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN flows filtered by category with subcategories EXPECT parent and child newest first with refund subtracted`() {
        // Prepare
        val expected = Triple(listOf(foodAtShop.id, foodRefund.id, foodAtHome.id, cafeOnTrip.id), Money(8_500, AMD), 4)

        // Do
        val selection = book.flows(AnalyticsFlowFilter(novemberPeriod, categoryId = food))
        val actual = Triple(selection.flows.map { it.operationId }, selection.total, selection.count)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN flows filtered by category without subcategories EXPECT only the category itself`() {
        // Prepare
        val expected = listOf(foodAtShop.id, foodRefund.id, foodAtHome.id)

        // Do
        val actual = book.flows(AnalyticsFlowFilter(novemberPeriod, categoryId = food, includeSubcategories = false))
            .flows.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN flows filtered by day EXPECT only that day`() {
        // Prepare
        val expected = listOf(taxiOnTripDay.id, cafeOnTrip.id)

        // Do
        val actual = book.flows(AnalyticsFlowFilter(novemberPeriod, date = LocalDate(2026, 11, 5))).flows.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income flows filtered EXPECT only incomes without money brought back from savings`() {
        // Prepare
        val expected = listOf(salaryIncome.id)

        // Do
        val actual = book.flows(AnalyticsFlowFilter(novemberPeriod, type = FlowType.INCOME)).flows.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN flows filtered by payee EXPECT only that payee`() {
        // Prepare
        val expected = listOf(foodAtShop.id)

        // Do
        val actual = book.flows(AnalyticsFlowFilter(novemberPeriod, payeeId = shop)).flows.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }
}
