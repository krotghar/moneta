package app.moneytracker.feature.accounts.card

import app.moneytracker.core.model.operation.Operation

/** Operations of the account history shown at first and added by each load. */
internal const val HISTORY_PAGE_SIZE = 100

/**
 * The first [limit] of [operations] (newest first) rounded up to whole days, so a day is never cut in two
 * between pages.
 */
internal fun firstDays(operations: List<Operation>, limit: Int): List<Operation> {
    if (operations.size <= limit) return operations
    val lastDate = operations[limit - 1].date
    return operations.takeWhile { it.date >= lastDate }
}
