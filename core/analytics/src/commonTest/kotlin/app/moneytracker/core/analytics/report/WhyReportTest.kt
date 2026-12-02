package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AMD
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.baseInput
import app.moneytracker.core.analytics.cafe
import app.moneytracker.core.analytics.card
import app.moneytracker.core.analytics.food
import app.moneytracker.core.analytics.operationTemplate
import app.moneytracker.core.analytics.taxi
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.uuid.Uuid

private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))
private val shop = PayeeId(Uuid.fromLongs(0, 61))

private val twoAMonthBefore = listOf(8, 9, 10).flatMapIndexed { index, month ->
    listOf(3, 4).map { day ->
        operationTemplate.copy(
            id = OperationId(Uuid.fromLongs(0, 4000L + index * 10 + day)), date = LocalDate(2026, month, day),
            details = OperationDetails.Expense(card, 100_000, food, null),
        )
    }
}
private val fourSmallInNovember = (3..6).map { day ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 4100L + day)), date = LocalDate(2026, 11, day),
        details = OperationDetails.Expense(card, 100_000, food, null),
    )
}
private val twoBigInNovember = (3..4).map { day ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 4200L + day)), date = LocalDate(2026, 11, day),
        details = OperationDetails.Expense(card, 200_000, food, null),
    )
}
private val novemberCafe = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 4300)), date = LocalDate(2026, 11, 7), details = OperationDetails.Expense(card, 100_000, cafe, null),
)
private val novemberAtShop = fourSmallInNovember.mapIndexed { index, operation ->
    if (index < 2) operation.copy(details = OperationDetails.Expense(card, 100_000, food, shop)) else operation
}
private val historyAnchor = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 4400)), date = LocalDate(2026, 1, 10), details = OperationDetails.Expense(card, 1_000, taxi, null),
)

private fun whyOf(operations: List<Operation>) =
    AnalyticsBook.build(baseInput.copy(operations = operations)).why(food, november)

class WhyReportTest {
    @Test
    fun `WHEN more operations at the same ticket EXPECT the whole growth explained by frequency`() {
        // Prepare
        val expected = Triple(Money(200_000, AMD), Money(0, AMD), 2.0)

        // Do
        val report = assertNotNull(whyOf(twoAMonthBefore + fourSmallInNovember))
        val actual = Triple(report.frequencyEffect, report.ticketEffect, report.countBase)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same number of operations at a higher ticket EXPECT the whole growth explained by ticket`() {
        // Prepare
        val expected = Triple(Money(0, AMD), Money(200_000, AMD), Money(200_000, AMD))

        // Do
        val report = assertNotNull(whyOf(twoAMonthBefore + twoBigInNovember))
        val actual = Triple(report.frequencyEffect, report.ticketEffect, report.ticketCurrent)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a subcategory appears EXPECT it listed as new`() {
        // Prepare
        val expected = true

        // Do
        val report = assertNotNull(whyOf(twoAMonthBefore + fourSmallInNovember + novemberCafe))
        val actual = report.subcategories.first { it.categoryId == cafe }.delta?.isNew

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new place appears EXPECT payee delta new`() {
        // Prepare
        val expected = listOf(true)

        // Do
        val report = assertNotNull(whyOf(twoAMonthBefore + novemberAtShop))
        val actual = report.payees.map { it.delta.isNew }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two of four operations have a payee EXPECT their count`() {
        // Prepare
        val expected = Pair(2, 4)

        // Do
        val report = assertNotNull(whyOf(twoAMonthBefore + novemberAtShop))
        val actual = Pair(report.operationsWithPayee, report.operationCount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN base has no operations EXPECT growth counted as frequency and no base ticket`() {
        // Prepare
        val expected = Triple(Money(400_000, AMD), Money(0, AMD), null)

        // Do
        val report = assertNotNull(whyOf(listOf(historyAnchor) + fourSmallInNovember))
        val actual = Triple(report.frequencyEffect, report.ticketEffect, report.ticketBase)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN base is not available EXPECT no report`() {
        // Prepare
        val expected = null

        // Do
        val actual = whyOf(fourSmallInNovember)

        // Check
        assertEquals(expected, actual)
    }
}
