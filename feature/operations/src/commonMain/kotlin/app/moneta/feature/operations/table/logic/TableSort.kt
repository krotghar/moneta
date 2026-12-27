package app.moneta.feature.operations.table.logic

internal enum class TableSortKey { Date, Amount }

/** The planned rows stay above, sorted by the same rule; equal rows keep the order they come in. */
internal data class TableSort(val key: TableSortKey = TableSortKey.Date, val descending: Boolean = true) {

    fun sorted(rows: List<TableRow>): List<TableRow> = rows.sortedWith(
        compareByDescending<TableRow> { it.planned }.then(
            when (key) {
                TableSortKey.Date -> if (descending) compareByDescending { it.date } else compareBy { it.date }
                // An amount without a rate cannot be compared: it goes last either way.
                TableSortKey.Amount -> compareBy<TableRow> { it.mainMinor == null }
                    .then(if (descending) compareByDescending { it.mainMinor } else compareBy { it.mainMinor })
            },
        ),
    )
}
