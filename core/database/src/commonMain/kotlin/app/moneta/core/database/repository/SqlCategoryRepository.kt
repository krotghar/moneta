package app.moneta.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.internal.ChangeType
import app.moneta.core.database.internal.EntityType
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.internal.WriteScope
import app.moneta.core.database.internal.toBool
import app.moneta.core.database.internal.toDb
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.IdGenerator
import app.moneta.core.model.repository.CategoryRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import app.moneta.core.database.Category as CategoryRow

internal class SqlCategoryRepository(
    private val database: MonetaDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
) : CategoryRepository {
    private val queries get() = database.categoryQueries

    override fun observeCategories(includeArchived: Boolean): Flow<List<Category>> =
        queries.selectAll().asFlow().mapToList(dispatcher).map { rows ->
            rows.map { it.toAlive() }.filter { includeArchived || !it.archived }.sortedByName { it.name }
        }
            // The query depends on operations too: most of their writes leave the categories as they were.
            .distinctUntilChanged()

    override fun observeCategory(id: CategoryId): Flow<Category?> =
        queries.selectById(id.value.toString()).asFlow().mapToOneOrNull(dispatcher).map { it?.toAlive() }.distinctUntilChanged()

    override suspend fun create(input: CategoryInput, externalRef: ExternalRef?): CategoryId {
        val id = idGenerator.newId()
        writer.write {
            input.parentId?.let { requireValidParent(it.value.toString()) }
            queries.insert(
                CategoryRow(
                    id = id.toString(),
                    parent_id = input.parentId?.value?.toString(),
                    name = input.name,
                    kind = input.kind.name,
                    archived = input.archived.toDb(),
                    is_system = 0L,
                    color = input.color?.toLong(),
                    icon = input.icon,
                    external_source = externalRef?.source?.name,
                    external_id = externalRef?.id,
                    created_at = now,
                    updated_at = now,
                    deleted_at = null,
                    author_id = authorId,
                ),
            )
            logChange(EntityType.CATEGORY, id.toString(), ChangeType.CREATE)
        }
        return CategoryId(id)
    }

    override suspend fun update(id: CategoryId, input: CategoryInput, putBack: Boolean) {
        val key = id.value.toString()
        writer.write {
            val current = database.requireCategory(key)
            if (current.is_system.toBool()) throw DomainException.Conflict("System category cannot be changed")
            input.parentId?.let { parent ->
                val parentKey = parent.value.toString()
                if (parentKey == key) throw DomainException.InvalidInput("Category cannot be its own parent")
                if (queries.countLiveChildren(key).executeAsOne() > 0) {
                    throw DomainException.Conflict("Category with children cannot get a parent")
                }
                requireValidParent(parentKey, putBack)
            }
            queries.update(
                parentId = input.parentId?.value?.toString(),
                name = input.name,
                kind = input.kind.name,
                archived = input.archived.toDb(),
                color = input.color?.toLong(),
                icon = input.icon,
                updatedAt = now,
                id = key,
            )
            logChange(EntityType.CATEGORY, key, ChangeType.UPDATE)
        }
    }

    override suspend fun delete(id: CategoryId) {
        val key = id.value.toString()
        writer.write {
            val current = database.requireCategory(key)
            if (current.is_system.toBool()) throw DomainException.Conflict("System category cannot be deleted")
            if (queries.countLiveChildren(key).executeAsOne() > 0) {
                throw DomainException.Conflict("Category $key has live subcategories")
            }
            if (queries.countLiveReferences(key).executeAsOne() > 0) {
                throw DomainException.Conflict("Category $key is referenced by live operations")
            }
            queries.softDelete(now, now, key)
            logChange(EntityType.CATEGORY, key, ChangeType.DELETE)
        }
    }

    override suspend fun restore(id: CategoryId) {
        val key = id.value.toString()
        writer.write {
            val row = queries.selectByIdIncludingDeleted(key).executeAsOneOrNull()
                ?: throw DomainException.NotFound("Category", key)
            if (row.deleted_at == null) return@write
            row.parent_id?.let { requireValidParent(it, putBack = true) }
            val taken = queries.selectAll().executeAsList().any {
                it.id != key && it.is_system == 0L && it.parent_id == row.parent_id && sameName(it.name, row.name) && commonKind(it.kind, row.kind)
            }
            if (taken) throw DomainException.NameTaken(row.name)
            queries.restore(now, key)
            logChange(EntityType.CATEGORY, key, ChangeType.UPDATE)
        }
    }

    override suspend fun findByExternalRef(ref: ExternalRef): Category? = withContext(dispatcher) {
        queries.selectByExternal(ref.source.name, ref.id).executeAsOneOrNull()
            ?.let { row -> queries.selectById(row.id).executeAsOneOrNull()?.toAlive() ?: row.toDomain() }
    }

    private fun CategoryRow.toAlive(): Category = copy(deleted_at = null).toDomain()

    private fun commonKind(a: String, b: String) = a == b || a == CategoryKind.BOTH.name || b == CategoryKind.BOTH.name

    /** A deleted parent is alive again with the subcategory that is [putBack] under it. */
    private fun WriteScope.requireValidParent(parentKey: String, putBack: Boolean = false) {
        val parent = if (putBack) {
            queries.selectByIdIncludingDeleted(parentKey).executeAsOneOrNull() ?: throw DomainException.CategoryGone(parentKey)
        } else {
            database.requireCategory(parentKey)
        }
        if (parent.is_system.toBool()) throw DomainException.Conflict("System category cannot be a parent")
        if (parent.parent_id != null) throw DomainException.InvalidInput("Categories have only two levels")
    }
}
