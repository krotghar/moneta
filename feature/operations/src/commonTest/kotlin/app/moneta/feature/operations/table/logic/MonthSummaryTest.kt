package app.moneta.feature.operations.table.logic

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.feature.operations.feed.AMD
import app.moneta.feature.operations.feed.FeedSums
import app.moneta.feature.operations.feed.cafeId
import app.moneta.feature.operations.feed.cardId
import app.moneta.feature.operations.feed.taxiId
import app.moneta.feature.operations.feed.today
import app.moneta.feature.operations.feed.usdCardId
import kotlin.test.Test
import kotlin.test.assertEquals

private val taxiInDollars = expense.copy(id = operationId(2), details = OperationDetails.Expense(usdCardId, 2_000, taxiId, null))
private val unsorted = expense.copy(id = operationId(3), details = OperationDetails.Expense(cardId, 10_000, null, null))
private val operations = listOf(expense, taxiInDollars, unsorted, income, transferOut, givenDebt, futureExpense)

class MonthSummaryTest {

    @Test
    fun `WHEN month is summed EXPECT transfers and planned left out and the largest spending first`() {
        // Prepare
        val expected = MonthSummary(
            income = FeedSums.Total(Money(500_000, AMD), approximate = false),
            expense = FeedSums.Total(Money(1_590_000, AMD), approximate = true),
            difference = FeedSums.Total(Money(-1_090_000, AMD), approximate = true),
            top = listOf(
                MonthSummary.Line(cafeId, "Кафе", FeedSums.Total(Money(800_000, AMD), approximate = false)),
                MonthSummary.Line(taxiId, "Такси", FeedSums.Total(Money(780_000, AMD), approximate = true)),
                MonthSummary.Line(null, "Без категории", FeedSums.Total(Money(10_000, AMD), approximate = false)),
            ),
        )

        // Do
        val actual = MonthSummary.of(operations, refsWith(), limit = 9)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN limit is less than the categories EXPECT only the largest`() {
        // Prepare
        val expected = listOf<Any?>(cafeId)

        // Do
        val actual = MonthSummary.of(operations, refsWith(), limit = 1).top.map { it.categoryId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month has nothing EXPECT no sums`() {
        // Prepare
        val expected = MonthSummary(null, null, null, emptyList())

        // Do
        val actual = MonthSummary.of(emptyList(), refsWith(), limit = 9)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN totals of the shown rows are asked EXPECT planned ones left out and transfers only counted`() {
        // Prepare
        val refs = refsWith()
        val rows = TableRowMapper.map(listOf(expense, income, transferOut, futureExpense), refs, emptySet()).rows +
            TableRowMapper.planned(listOf(PlannedOccurrence(monthlyRule, today)), refs)
        val sum = Money(500_000, AMD)
        val expected = TableTotals(3, "${formatAmount(sum, AmountSign.Minus)} · ${formatAmount(sum, AmountSign.Plus)}")

        // Do
        val actual = TableTotals.of(rows, refs)

        // Check
        assertEquals(expected, actual)
    }
}
