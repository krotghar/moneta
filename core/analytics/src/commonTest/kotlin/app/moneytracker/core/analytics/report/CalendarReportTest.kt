package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AMD
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.baseInput
import app.moneytracker.core.analytics.card
import app.moneytracker.core.analytics.food
import app.moneytracker.core.analytics.operationTemplate
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.recurring.RecurringOperationId
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val november = YearMonth(2026, 11)

private val eightDays = (1..8).map { day ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 6000L + day)), date = LocalDate(2026, 11, day),
        details = OperationDetails.Expense(card, day * 100_000L, food, null),
    )
}
private val octoberDay = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 6101)), date = LocalDate(2026, 10, 1), details = OperationDetails.Expense(card, 100_000, food, null),
)
private val novemberSecond = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 6102)), date = LocalDate(2026, 11, 1), details = OperationDetails.Expense(card, 200_000, food, null),
)
private val novemberThird = novemberSecond.copy(
    id = OperationId(Uuid.fromLongs(0, 6103)), date = LocalDate(2026, 11, 2), details = OperationDetails.Expense(card, 300_000, food, null),
)
private val mondayOne = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 6201)), date = LocalDate(2026, 11, 2), details = OperationDetails.Expense(card, 100_000, food, null),
)
private val mondayTwo = mondayOne.copy(
    id = OperationId(Uuid.fromLongs(0, 6202)), date = LocalDate(2026, 11, 9), details = OperationDetails.Expense(card, 300_000, food, null),
)
private val tuesdayByRule = mondayOne.copy(
    id = OperationId(Uuid.fromLongs(0, 6203)), date = LocalDate(2026, 11, 3), details = OperationDetails.Expense(card, 900_000, food, null),
    recurringOperationId = RecurringOperationId(Uuid.fromLongs(0, 1)),
)

class CalendarReportTest {
    @Test
    fun `WHEN eight days with different amounts EXPECT quartile levels and max on the biggest day`() {
        // Prepare
        val expected = listOf(
            HeatLevel.L1, HeatLevel.L1, HeatLevel.L2, HeatLevel.L2, HeatLevel.L3, HeatLevel.L3, HeatLevel.L4, HeatLevel.MAX,
        )

        // Do
        val calendar = AnalyticsBook.build(baseInput.copy(operations = eightDays)).calendarMonth(november)
        val actual = calendar.days.take(8).map { it.level }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN eight days with different amounts EXPECT the borders of the quartiles`() {
        // Prepare
        val expected = listOf(Money(200_000, AMD), Money(400_000, AMD), Money(600_000, AMD))

        // Do
        val actual = AnalyticsBook.build(baseInput.copy(operations = eightDays)).calendarMonth(november).thresholds

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a day has no spending EXPECT none and future days marked`() {
        // Prepare
        val expected = Triple(HeatLevel.NONE, false, true)

        // Do
        val days = AnalyticsBook.build(baseInput.copy(operations = eightDays)).calendarMonth(november).days
        val actual = Triple(days[8].level, days[8].isFuture, days[24].isFuture)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year asked EXPECT the same borders in every month`() {
        // Prepare
        val expected = Triple(
            listOf(Money(100_000, AMD), Money(200_000, AMD), Money(300_000, AMD)), Money(300_000, AMD), true,
        )

        // Do
        val year = AnalyticsBook.build(baseInput.copy(operations = listOf(octoberDay, novemberSecond, novemberThird))).calendarYear(2026)
        val actual = Triple(year.months[9].thresholds, year.months[10].max, year.months[9].thresholds == year.months[10].thresholds)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN weekdays reported EXPECT days without spending counted in the denominator`() {
        // Prepare
        val expected = Money(133_333, AMD)

        // Do
        val report = AnalyticsBook.build(baseInput.copy(operations = listOf(mondayOne, mondayTwo))).weekdays(AnalyticsPeriod.Month(november))
        val actual = report.days.first { it.dayOfWeek == DayOfWeek.MONDAY }.average

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN weekdays reported EXPECT operations of a rule left out`() {
        // Prepare
        val expected = Pair(Money(0, AMD), false)

        // Do
        val report = AnalyticsBook.build(baseInput.copy(operations = listOf(mondayOne, tuesdayByRule))).weekdays(AnalyticsPeriod.Month(november))
        val tuesday = report.days.first { it.dayOfWeek == DayOfWeek.TUESDAY }
        val actual = Pair(tuesday.average, tuesday.isMax)

        // Check
        assertEquals(expected, actual)
    }
}
