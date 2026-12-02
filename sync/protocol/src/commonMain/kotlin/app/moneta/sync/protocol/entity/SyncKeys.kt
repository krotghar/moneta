package app.moneta.sync.protocol.entity

/** Естественные ключи записей без собственного UUID (id записи в протоколе = ключ). */
object SyncKeys {
    fun budgetAllocation(categoryId: String, month: String): String = "$categoryId|$month"
    fun categoryGoal(categoryId: String): String = categoryId
    fun exchangeRate(date: String, base: String, quote: String): String = "$date|$base|$quote"
    fun setting(key: String): String = key
    fun hiddenRecurringPattern(key: String): String = key
    fun recurringOccurrence(recurringOperationId: String, date: String): String = "$recurringOperationId|$date"
}
