package app.moneta.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.internal.ChangeType
import app.moneta.core.database.internal.EntityType
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.model.recurring.RecurringPatternKey
import app.moneta.core.model.repository.HiddenRecurringPatternRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import app.moneta.core.database.Hidden_recurring_pattern as HiddenRow

internal class SqlHiddenRecurringPatternRepository(
    private val database: MonetaDatabase,
    private val writer: RecordWriter,
    private val dispatcher: CoroutineDispatcher,
) : HiddenRecurringPatternRepository {
    private val queries get() = database.hiddenRecurringPatternQueries

    override fun observeHidden(): Flow<Set<RecurringPatternKey>> =
        queries.selectAlive().asFlow().mapToList(dispatcher).map { rows ->
            rows.mapTo(HashSet()) { RecurringPatternKey(it.key) }
        }

    override suspend fun hide(key: RecurringPatternKey) {
        writer.write {
            val existing = queries.selectByKey(key.value).executeAsOneOrNull()
            when {
                existing == null -> {
                    queries.insert(
                        HiddenRow(
                            key = key.value,
                            created_at = now,
                            updated_at = now,
                            deleted_at = null,
                            author_id = authorId,
                        ),
                    )
                    logChange(EntityType.HIDDEN_RECURRING_PATTERN, key.value, ChangeType.CREATE)
                }
                existing.deleted_at != null -> {
                    queries.restore(now, key.value)
                    logChange(EntityType.HIDDEN_RECURRING_PATTERN, key.value, ChangeType.UPDATE)
                }
            }
        }
    }

    override suspend fun unhide(key: RecurringPatternKey) {
        writer.write {
            val existing = queries.selectByKey(key.value).executeAsOneOrNull()
            if (existing != null && existing.deleted_at == null) {
                queries.softDelete(now, now, key.value)
                logChange(EntityType.HIDDEN_RECURRING_PATTERN, key.value, ChangeType.DELETE)
            }
        }
    }
}
