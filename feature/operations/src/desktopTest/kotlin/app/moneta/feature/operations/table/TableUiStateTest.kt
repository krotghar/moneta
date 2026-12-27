package app.moneta.feature.operations.table

import app.moneta.feature.operations.table.logic.TableFilter
import app.moneta.feature.operations.table.logic.TableRefs
import app.moneta.feature.operations.table.logic.TableRowMapper
import app.moneta.feature.operations.table.logic.TableSort
import app.moneta.feature.operations.table.logic.TableTotals
import app.moneta.feature.operations.table.logic.TableView
import app.moneta.feature.operations.feed.FeedSearch
import kotlin.test.Test
import kotlin.test.assertEquals

private val refs = TableRefs(emptyList(), emptyList(), emptyList(), emptyList(), null, null, emptyMap(), standToday)

private fun content(view: TableView, known: Boolean): TableUiState.Content {
    val base = TableBase(TableRowMapper.map(emptyList(), refs, emptySet()), emptyList(), emptyList(), emptySet(), emptySet(), emptySet(), known)
    val filter = TableFilter(month = null, view = view)
    return TableUiState.Content(base, filter, TableSort(), emptyList(), TableTotals(0, null), FeedSearch.EMPTY)
}

class TableUiStateTest {

    @Test
    fun `WHEN there are no rows EXPECT nothing to mark unless the budget has yet to name those to sort out`() {
        // Prepare
        val contents = listOf(
            content(TableView.All, known = false),
            content(TableView.Uncategorized, known = false),
            content(TableView.Uncategorized, known = true),
        )
        val expected = listOf(true, false, true)

        // Do
        val actual = contents.map { it.hasNothing }

        // Check
        assertEquals(expected, actual)
    }
}
