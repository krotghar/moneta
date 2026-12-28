package app.moneta.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.internal.ChangeType
import app.moneta.core.database.internal.EntityType
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.internal.toDb
import app.moneta.core.database.internal.toUuid
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.IdGenerator
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import app.moneta.core.database.Tag as TagRow

internal class SqlTagRepository(
    private val database: MonetaDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
) : TagRepository {
    private val queries get() = database.tagQueries

    override fun observeTags(includeArchived: Boolean): Flow<List<Tag>> =
        queries.selectAll().asFlow().mapToList(dispatcher).map { rows ->
            rows.map { it.toAlive() }.filter { includeArchived || !it.archived }.sortedByName { it.name }
        }.distinctUntilChanged()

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

    override suspend fun restore(id: TagId) {
        val key = id.value.toString()
        writer.write {
            val row = queries.selectByIdIncludingDeleted(key).executeAsOneOrNull()
                ?: throw DomainException.NotFound("Tag", key)
            if (row.deleted_at == null) return@write
            if (queries.selectAll().executeAsList().any { it.id != key && sameName(it.name, row.name) }) throw DomainException.NameTaken(row.name)
            queries.restore(now, key)
            logChange(EntityType.TAG, key, ChangeType.UPDATE)
        }
    }

    override suspend fun findByExternalRef(ref: ExternalRef): Tag? = withContext(dispatcher) {
        queries.selectByExternal(ref.source.name, ref.id).executeAsOneOrNull()
            ?.let { row -> queries.selectById(row.id).executeAsOneOrNull()?.toAlive() ?: row.toDomain() }
    }

    override suspend fun findByName(name: String): TagId? = withContext(dispatcher) {
        queries.selectAll().executeAsList()
            .firstOrNull { sameName(it.name, name) }
            ?.let { TagId(it.id.toUuid()) }
    }

    private fun TagRow.toAlive(): Tag = copy(deleted_at = null).toDomain()
}
