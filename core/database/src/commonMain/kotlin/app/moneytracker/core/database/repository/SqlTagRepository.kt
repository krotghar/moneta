package app.moneytracker.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.internal.ChangeType
import app.moneytracker.core.database.internal.EntityType
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.internal.toDb
import app.moneytracker.core.database.internal.toUuid
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.IdGenerator
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.core.model.tag.Tag
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.model.tag.TagInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import app.moneytracker.core.database.Tag as TagRow

internal class SqlTagRepository(
    private val database: MoneyTrackerDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
) : TagRepository {
    private val queries get() = database.tagQueries

    override fun observeTags(includeArchived: Boolean): Flow<List<Tag>> =
        queries.selectAll().asFlow().mapToList(dispatcher).map { rows ->
            rows.map { it.toDomain() }.filter { includeArchived || !it.archived }.sortedByName { it.name }
        }

    override suspend fun create(input: TagInput, externalRef: ExternalRef?): TagId {
        val id = idGenerator.newId()
        writer.write {
            queries.insert(
                TagRow(
                    id = id.toString(),
                    name = input.name,
                    archived = input.archived.toDb(),
                    external_source = externalRef?.source?.name,
                    external_id = externalRef?.id,
                    created_at = now,
                    updated_at = now,
                    deleted_at = null,
                    author_id = authorId,
                ),
            )
            logChange(EntityType.TAG, id.toString(), ChangeType.CREATE)
        }
        return TagId(id)
    }

    override suspend fun update(id: TagId, input: TagInput) {
        val key = id.value.toString()
        writer.write {
            database.requireTag(key)
            queries.update(input.name, input.archived.toDb(), now, key)
            logChange(EntityType.TAG, key, ChangeType.UPDATE)
        }
    }

    override suspend fun delete(id: TagId) {
        val key = id.value.toString()
        writer.write {
            database.requireTag(key)
            if (queries.countLiveReferences(key).executeAsOne() > 0) {
                throw DomainException.Conflict("Tag $key is referenced by live operations")
            }
            queries.softDelete(now, now, key)
            logChange(EntityType.TAG, key, ChangeType.DELETE)
        }
    }

    override suspend fun findByExternalRef(ref: ExternalRef): Tag? = withContext(dispatcher) {
        queries.selectByExternal(ref.source.name, ref.id).executeAsOneOrNull()?.toDomain()
    }

    override suspend fun findByName(name: String): TagId? = withContext(dispatcher) {
        val wanted = name.trim().lowercase()
        queries.selectAll().executeAsList()
            .firstOrNull { it.name.trim().lowercase() == wanted }
            ?.let { TagId(it.id.toUuid()) }
    }
}
