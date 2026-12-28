package app.moneta.core.database.internal

import app.moneta.core.database.MonetaDatabase
import app.moneta.core.model.common.AuthorProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlin.time.Clock

internal class RecordWriter(
    private val database: MonetaDatabase,
    private val clock: Clock,
    private val authorProvider: AuthorProvider,
    private val dispatcher: CoroutineDispatcher,
) {
    private val keptAccounts = KeptAccounts()

    suspend fun <R> write(block: WriteScope.() -> R): R = withContext(dispatcher) {
        val authorId = authorProvider.currentAuthorId().value.toString()
        val now = clock.now().toEpochMilliseconds()
        database.transactionWithResult {
            val scope = WriteScope(database, now, authorId)
            scope.block().also { keptAccounts.settle(scope) }
        }
    }
}

internal class WriteScope(val database: MonetaDatabase, val now: Long, val authorId: String) {
    /** Accounts a record referred to before this write, and those it refers to again because it was put back. */
    internal val left = mutableSetOf<String>()
    internal val returned = mutableSetOf<String>()

    /** An operation or a rule of these accounts was deleted or changed. */
    fun leaves(vararg accountIds: String?) {
        accountIds.filterNotNullTo(left)
    }

    /** An undo brought an operation or a rule back to these accounts. */
    fun returnsTo(vararg accountIds: String?) {
        accountIds.filterNotNullTo(returned)
    }

    fun logChange(type: EntityType, id: String, change: ChangeType) {
        database.changeLogQueries.insert(type.name, id, change.name, now)
    }
}
