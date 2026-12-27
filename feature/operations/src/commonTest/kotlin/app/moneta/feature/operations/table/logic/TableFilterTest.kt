package app.moneta.feature.operations.table.logic

import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.feature.operations.feed.cafeId
import app.moneta.feature.operations.feed.cardId
import app.moneta.feature.operations.feed.foodId
import app.moneta.feature.operations.feed.homeTagId
import app.moneta.feature.operations.feed.taxiId
import app.moneta.feature.operations.feed.today
import app.moneta.feature.operations.feed.usdCardId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

private val november = YearMonth(2026, 11)
private val october = YearMonth(2026, 10)
private val december = YearMonth(2026, 12)

private val octoberTaxi = expense.copy(
    id = operationId(2), date = LocalDate(2026, 10, 3), details = OperationDetails.Expense(cardId, 90_000, taxiId, null), comment = "в аэропорт", tagIds = emptySet(),
)
private val octoberUncategorized = octoberTaxi.copy(id = operationId(3), details = OperationDetails.Expense(cardId, 10_000, null, null), comment = null)
private val toDeposit = transferOut.copy(id = operationId(4), tagIds = emptySet())
private val directFood = expense.copy(id = operationId(5), details = OperationDetails.Expense(cardId, 1_000, foodId, null), tagIds = emptySet())
private val anyDebt = receivedDebt.copy(id = operationId(6), tagIds = emptySet())
private val operations = listOf(expense, toDeposit, directFood, anyDebt, octoberTaxi, octoberUncategorized)

private val overdue = PlannedOccurrence(monthlyRule, LocalDate(2026, 9, 28))
private val waiting = PlannedOccurrence(monthlyRule, LocalDate(2026, 11, 28))
private val coming = PlannedOccurrence(monthlyRule, LocalDate(2026, 12, 28))
private val occurrences = listOf(overdue, waiting, coming)

class TableFilterTest {

    private fun matcher(filter: TableFilter) = refsWith().let { TableMatcher(filter, it.categories, it.names, setOf(octoberUncategorized.id), today) }

    private fun found(filter: TableFilter) = operations.filter { matcher(filter).accepts(it) }

    private fun planned(filter: TableFilter) = occurrences.filter { matcher(filter).accepts(it) }

    @Test
    fun `WHEN month is chosen EXPECT only its operations`() {
        // Prepare
        val expected = listOf(octoberTaxi, octoberUncategorized)

        // Do
        val actual = found(TableFilter(october))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN search is on EXPECT all time looked through`() {
        // Prepare
        val expected = listOf(octoberTaxi)

        // Do
        val actual = found(TableFilter(november, query = "АЭРОПОРТ"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN uncategorized view is on EXPECT the operations the budget named, of all time`() {
        // Prepare
        val expected = listOf(octoberUncategorized) to emptyList<PlannedOccurrence>()
        val filter = TableFilter(november, view = TableView.Uncategorized)

        // Do
        val actual = found(filter) to planned(filter)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN awaiting view is on EXPECT only occurrences whose day has come, of all time`() {
        // Prepare
        val expected = emptyList<Any>() to listOf(overdue, waiting)
        val filter = TableFilter(december, view = TableView.Awaiting)

        // Do
        val actual = found(filter) to planned(filter)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group is chosen EXPECT its subcategories too`() {
        // Prepare
        val expected = listOf(expense, toDeposit, directFood)

        // Do
        val actual = found(TableFilter(november, categoryId = foodId))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory is chosen EXPECT the group itself left out`() {
        // Prepare
        val expected = listOf(expense, toDeposit)

        // Do
        val actual = found(TableFilter(november, categoryId = cafeId))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is the target of a transfer EXPECT the transfer found`() {
        // Prepare
        val expected = listOf(toDeposit)

        // Do
        val actual = found(TableFilter(null, accountId = depositId))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN kind or tag is chosen EXPECT only operations of the kind and with the tag`() {
        // Prepare
        val expected = listOf(listOf(toDeposit), listOf(anyDebt), listOf(expense))

        // Do
        val actual = listOf(
            found(TableFilter(november, kind = OperationKind.TRANSFER)),
            found(TableFilter(november, kind = OperationKind.DEBT)),
            found(TableFilter(november, tagId = homeTagId)),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN current month is shown EXPECT its occurrences and the overdue ones of past months`() {
        // Prepare
        val expected = listOf(overdue, waiting)

        // Do
        val actual = planned(TableFilter(november))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN past, coming month or all time is shown EXPECT none, its own and every occurrence`() {
        // Prepare
        val expected = listOf(emptyList(), listOf(coming), occurrences)

        // Do
        val actual = listOf(YearMonth(2026, 9), december, null).map { planned(TableFilter(it)) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN search or tag is on or another account, category or kind is chosen EXPECT no occurrences`() {
        // Prepare
        val expected = List(5) { emptyList<PlannedOccurrence>() }

        // Do
        val actual = listOf(
            TableFilter(november, query = "Пиццерия"),
            TableFilter(november, tagId = homeTagId),
            TableFilter(november, accountId = usdCardId),
            TableFilter(november, categoryId = taxiId),
            TableFilter(november, kind = OperationKind.INCOME),
        ).map { planned(it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN counters are asked EXPECT everything to sort out and every occurrence whose day has come`() {
        // Prepare
        val expected = TableCounters(uncategorized = 1, awaiting = 2)

        // Do
        val actual = TableCounters.of(setOf(octoberUncategorized.id), occurrences, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is stepped EXPECT it kept inside the range and all time left for the last month`() {
        // Prepare
        val months = october..december
        val expected = listOf(december, december, october, october, october)

        // Do
        val actual = listOf(
            TableFilter(november).step(1, november, months),
            TableFilter(december).step(1, november, months),
            TableFilter(november).step(-1, november, months),
            TableFilter(october).step(-1, november, months),
            TableFilter(null).step(1, october, months),
        ).map { it.month }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN search or another view is on EXPECT steps ignored`() {
        // Prepare
        val filters = listOf(TableFilter(november, query = "кафе"), TableFilter(november, view = TableView.Awaiting))
        val expected = filters

        // Do
        val actual = filters.map { it.step(-1, november, october..december) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN months are listed EXPECT from the horizon of the plan back to the first operation`() {
        // Prepare
        val expected = listOf(december, november, october) to listOf(december, november)

        // Do
        val actual = TableMonths.list(TableMonths.range(LocalDate(2026, 10, 3), today)) to TableMonths.list(TableMonths.range(null, today))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rows of both sorts are matched EXPECT each looked at by its own rule`() {
        // Prepare
        val refs = refsWith()
        val rows = TableRowMapper.map(operations, refs, emptySet()).rows + TableRowMapper.planned(occurrences, refs)
        val expected = listOf<Any?>(octoberTaxi, octoberUncategorized)

        // Do
        val actual = rows.filter(matcher(TableFilter(october))::accepts).map { it.operation ?: it.occurrence }

        // Check
        assertEquals(expected, actual)
    }
}
