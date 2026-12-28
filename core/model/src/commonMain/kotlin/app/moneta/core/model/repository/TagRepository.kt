package app.moneta.core.model.repository

import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.flow.Flow

/** A deleted tag that a live operation has is alive everywhere here, like a payee ([PayeeRepository]). */
interface TagRepository {
    fun observeTags(includeArchived: Boolean = true): Flow<List<Tag>>
    suspend fun create(input: TagInput, externalRef: ExternalRef? = null): TagId
    suspend fun update(id: TagId, input: TagInput)
    suspend fun delete(id: TagId)

    /**
     * Brings a soft-deleted tag back with the same id, creation time and import key; a live one stays as it is.
     *
     * @throws app.moneta.core.model.common.DomainException.NotFound for an unknown id.
     * @throws app.moneta.core.model.common.DomainException.NameTaken if a live tag has this name; nothing is written.
     */
    suspend fun restore(id: TagId)

    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findByExternalRef(ref: ExternalRef): Tag?
    suspend fun findByName(name: String): TagId?
}
