package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AMD
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.baseInput
import app.moneytracker.core.analytics.card
import app.moneytracker.core.analytics.food
import app.moneytracker.core.analytics.operationTemplate
import app.moneytracker.core.analytics.salary
import app.moneytracker.core.analytics.clip
import app.moneytracker.core.analytics.today
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))

private val yearOfSpending = (1..11).flatMap { month ->
    listOf(
        operationTemplate.copy(
            id = OperationId(Uuid.fromLongs(0, 8000L + month)), date = LocalDate(2026, month, 5),
            details = OperationDetails.Expense(card, if (month % 2 == 0) 300_000L else 100_000L, food, null),
        ),
        operationTemplate.copy(
            id = OperationId(Uuid.fromLongs(0, 8100L + month)), date = LocalDate(2026, month, 6),
            details = OperationDetails.Income(card, 5_000_000, salary, null),
        ),
    )
}
private val yearBook = AnalyticsBook.build(baseInput.copy(operations = yearOfSpending))

class SummaryReportTest {
    @Test
    fun `WHEN summary built EXPECT every field equal to its own report`() {
        // Prepare
        val expected = AnalyticsSummary(
            clip = november.clip(today),
            isEmpty = false,
            pace = yearBook.pace(november),
            trends = yearBook.trends(november),
            categories = yearBook.categories(november),
            incomeExpense = yearBook.incomeExpense(november),
            capital = yearBook.capital(november),
            planFact = yearBook.planFact(november),
            compare = yearBook.compare(november, ComparisonBase.PREVIOUS),
            recurring = RecurringSummary(0, 0, Money(0, AMD), 0),
            top = yearBook.top(november, limit = 3),
            calendar = yearBook.calendarMonth(YearMonth(2026, 11)),
            weekdays = yearBook.weekdays(november),
            reserve = yearBook.reserve(november),
        )

        // Do
        val actual = yearBook.summary(november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN book has no operations EXPECT empty summary`() {
        // Prepare
        val expected = true

        // Do
        val actual = AnalyticsBook.build(baseInput).summary(november).isEmpty

        // Check
        assertEquals(expected, actual)
    }
}
