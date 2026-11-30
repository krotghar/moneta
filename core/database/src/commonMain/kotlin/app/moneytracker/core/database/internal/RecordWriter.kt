package app.moneytracker.core.database.internal

import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.model.common.AuthorProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlin.time.Clock

internal class RecordWriter(
    private val database: MoneyTrackerDatabase,
    private val clock: Clock,
    private val authorProvider: AuthorProvider,
    private val dispatcher: CoroutineDispatcher,
) {
    suspend fun <R> write(block: WriteScope.() -> R): R = withContext(dispatcher) {
        val authorId = authorProvider.currentAuthorId().value.toString()
        val now = clock.now().toEpochMilliseconds()
        database.transactionWithResult { WriteScope(database, now, authorId).block() }
    }
}

internal class WriteScope(val database: MoneyTrackerDatabase, val now: Long, val authorId: String) {
    fun logChange(type: EntityType, id: String, change: ChangeType) {
        database.changeLogQueries.insert(type.name, id, change.name, now)
    }
}
