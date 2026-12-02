package app.moneytracker.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.internal.ChangeType
import app.moneytracker.core.database.internal.EntityType
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.model.recurring.RecurringPatternKey
import app.moneytracker.core.model.repository.HiddenRecurringPatternRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import app.moneytracker.core.database.Hidden_recurring_pattern as HiddenRow

internal class SqlHiddenRecurringPatternRepository(
    private val database: MoneyTrackerDatabase,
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
