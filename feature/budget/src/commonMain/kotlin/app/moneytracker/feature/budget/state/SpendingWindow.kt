package app.moneytracker.feature.budget.state

/** Window over the operations of an envelope's «Расход» tab: the first [PAGE_SIZE], then [PAGE_SIZE] more at a time. */
internal object SpendingWindow {
    const val PAGE_SIZE = 100

    fun <T> shown(items: List<T>, limit: Int): List<T> = items.take(limit)

    fun hasMore(size: Int, limit: Int): Boolean = size > limit

    fun nextLimit(limit: Int): Int = limit + PAGE_SIZE
}
