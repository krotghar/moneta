package app.moneta.feature.operations.table.logic

import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.feature.operations.feed.cardId
import app.moneta.feature.operations.feed.usdCardId
import app.moneta.core.model.operation.Operation
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private fun spent(number: Int, day: Int, minor: Long): Operation =
    expense.copy(id = operationId(number), date = LocalDate(2026, 11, day), details = OperationDetails.Expense(cardId, minor, null, null))

private val small = spent(1, 28, 1_000)
private val sameDay = spent(2, 28, 9_000)
private val sameAmount = spent(3, 20, 1_000)
private val dollars = spent(4, 25, 1).copy(details = OperationDetails.Expense(usdCardId, 5_000, null, null))
private val early = PlannedOccurrence(monthlyRule, LocalDate(2026, 11, 28))
private val late = PlannedOccurrence(monthlyRule, LocalDate(2026, 12, 28))

class TableSortTest {

    private fun sorted(sort: TableSort, refs: TableRefs = refsWith()): List<Any?> {
        val rows = TableRowMapper.map(listOf(small, sameDay, dollars, sameAmount), refs, emptySet()).rows + TableRowMapper.planned(listOf(early, late), refs)
        return sort.sorted(rows).map { it.operation ?: it.occurrence }
    }

    @Test
    fun `WHEN sorted by date EXPECT planned rows above and equal dates in the order of the repository`() {
        // Prepare
        val expected = listOf<Any?>(late, early, small, sameDay, dollars, sameAmount) to listOf<Any?>(early, late, sameAmount, dollars, small, sameDay)

        // Do
        val actual = sorted(TableSort()) to sorted(TableSort(descending = false))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sorted by amount EXPECT planned rows above and amounts compared in the main currency`() {
        // Prepare
        val expected = listOf<Any?>(early, late, dollars, sameDay, small, sameAmount) to listOf<Any?>(early, late, small, sameAmount, sameDay, dollars)

        // Do
        val actual = sorted(TableSort(TableSortKey.Amount)) to sorted(TableSort(TableSortKey.Amount, descending = false))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount has no rate EXPECT it last in both directions`() {
        // Prepare
        val refs = refsWith(noRate)
        val expected = listOf<Any?>(dollars, dollars)

        // Do
        val actual = listOf(true, false).map { sorted(TableSort(TableSortKey.Amount, descending = it), refs).last() }

        // Check
        assertEquals(expected, actual)
    }
}
