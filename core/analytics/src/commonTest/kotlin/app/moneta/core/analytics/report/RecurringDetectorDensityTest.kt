package app.moneta.core.analytics.report

import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.RecurringMark
import app.moneta.core.analytics.USD
import app.moneta.core.analytics.baseInput
import app.moneta.core.analytics.cafe
import app.moneta.core.analytics.card
import app.moneta.core.analytics.meta
import app.moneta.core.analytics.operationTemplate
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val twentySixMonths = (0 until 26).map { index ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 9000L + index)), date = LocalDate(2024, 10, 10).plus(index, DateTimeUnit.MONTH),
        details = OperationDetails.Expense(card, 1_000_000, cafe, null),
    )
}
private val tenWeeks = (0 until 10).map { index ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 9100L + index)), date = LocalDate(2026, 9, 13).plus(index * 7, DateTimeUnit.DAY),
        details = OperationDetails.Expense(card, 1_000_000, cafe, null),
    )
}
private val everyThirdDay = (0 until 30).map { index ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 9200L + index)), date = LocalDate(2026, 8, 20).plus(index * 3, DateTimeUnit.DAY),
        details = OperationDetails.Expense(card, 1_000_000L + (index % 3) * 50_000, cafe, null),
    )
}
private fun groceries(comment: String?) = (0 until 9).flatMap { week ->
    val start = LocalDate(2026, 9, 20).plus(week * 6, DateTimeUnit.DAY)
    listOf(0 to 1_000_000L, 2 to 3_000_000L, 4 to 3_000_000L).map { (shift, amount) ->
        operationTemplate.copy(
            id = OperationId(Uuid.fromLongs(0, 9600L + week * 3 + shift / 2)), date = start.plus(shift, DateTimeUnit.DAY),
            details = OperationDetails.Expense(card, amount, cafe, null), comment = comment,
        )
    }
}
private val netflixInDollars = listOf(LocalDate(2026, 8, 10), LocalDate(2026, 9, 10), LocalDate(2026, 10, 10)).mapIndexed { index, date ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 9300L + index)), date = date,
        details = OperationDetails.Expense(card, 160_000, cafe, null, Money(399, USD), ConversionSource.BANK_CARD),
    )
}
private val dollarRule = RecurringOperation(
    RecurringOperationId(Uuid.fromLongs(0, 9400)),
    OperationDetails.Expense(card, 161_000, cafe, null, Money(399, USD), ConversionSource.BANK_CARD), null,
    RecurrenceRule(LocalDate(2026, 8, 10), null, PeriodUnit.MONTH, 1), null, meta,
)
private val stale = listOf(LocalDate(2026, 5, 10), LocalDate(2026, 6, 10), LocalDate(2026, 7, 10)).mapIndexed { index, date ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 9500L + index)), date = date, details = OperationDetails.Expense(card, 1_000_000, cafe, null),
    )
}

private fun periodsOf(operations: List<Operation>) =
    AnalyticsBook.build(baseInput.copy(operations = operations)).recurring().patterns.map { it.period }

class RecurringDetectorDensityTest {
    @Test
    fun `WHEN monthly payments last twenty six months EXPECT exactly one monthly pattern`() {
        // Prepare
        val expected = listOf(RecurrencePeriod.MONTH)

        // Do
        val actual = periodsOf(twentySixMonths)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN weekly payments last ten weeks EXPECT exactly one weekly pattern`() {
        // Prepare
        val expected = listOf(RecurrencePeriod.WEEK)

        // Do
        val actual = periodsOf(tenWeeks)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN similar payments come every third day EXPECT no pattern`() {
        // Prepare
        val expected = emptyList<RecurrencePeriod>()

        // Do
        val actual = periodsOf(everyThirdDay)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN small purchases without comment every six days among bigger ones EXPECT no weekly pattern`() {
        // Prepare
        val expected = emptyList<RecurrencePeriod>()

        // Do
        val actual = periodsOf(groceries(comment = null))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same purchases have one comment EXPECT weekly pattern kept`() {
        // Prepare
        val expected = listOf(RecurrencePeriod.WEEK)

        // Do
        val actual = periodsOf(groceries(comment = "Кофе"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payments of a dense group EXPECT them not marked as detected`() {
        // Prepare
        val expected = emptyList<RecurringMark>()

        // Do
        val actual = AnalyticsBook.build(baseInput.copy(operations = everyThirdDay)).flows.mapNotNull { it.recurring }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dollar subscription from a dram card has a rule with the dollar amount EXPECT pattern regular`() {
        // Prepare
        val expected = Pair(true, dollarRule.id)

        // Do
        val pattern = AnalyticsBook.build(baseInput.copy(operations = netflixInDollars, recurringOperations = listOf(dollarRule)))
            .recurring().patterns.single()
        val actual = Pair(pattern.isRegular, pattern.ruleId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pattern is stale EXPECT it not listed but its payments marked as detected`() {
        // Prepare
        val expected = Pair(emptyList<RecurrencePeriod>(), List(3) { RecurringMark.DETECTED })

        // Do
        val book = AnalyticsBook.build(baseInput.copy(operations = stale))
        val actual = Pair(book.recurring().patterns.map { it.period }, book.flows.map { it.recurring })

        // Check
        assertEquals(expected, actual)
    }
}
