package app.moneta.core.model.repository

import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.flow.Flow

interface TagRepository {
    fun observeTags(includeArchived: Boolean = true): Flow<List<Tag>>
    suspend fun create(input: TagInput, externalRef: ExternalRef? = null): TagId
    suspend fun update(id: TagId, input: TagInput)
    suspend fun delete(id: TagId)
    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findByExternalRef(ref: ExternalRef): Tag?
    suspend fun findByName(name: String): TagId?
}
