package app.moneta.core.model.repository

import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.common.ExternalRef
import kotlinx.coroutines.flow.Flow

/**
 * A deleted category that a live operation or rule, money allocated to it or a live subcategory refers to is alive
 * everywhere here, like an account ([AccountRepository]).
 */
interface CategoryRepository {
    /** Includes the system "uncategorized" category. */
    fun observeCategories(includeArchived: Boolean = true): Flow<List<Category>>
    fun observeCategory(id: CategoryId): Flow<Category?>
    suspend fun create(input: CategoryInput, externalRef: ExternalRef? = null): CategoryId
    /** With [putBack] — an undo — a parent deleted since comes back as in [restore]. */
    suspend fun update(id: CategoryId, input: CategoryInput, putBack: Boolean = false)
    suspend fun delete(id: CategoryId)

    /**
     * Brings a soft-deleted category back with the same id, creation time and import key; a live one stays as it is.
     *
     * @throws app.moneta.core.model.common.DomainException.NotFound for an unknown id or a parent deleted since.
     * @throws app.moneta.core.model.common.DomainException.NameTaken if a live category of the same level and a common
     * kind has this name; nothing is written.
     */
    suspend fun restore(id: CategoryId)

    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findByExternalRef(ref: ExternalRef): Category?
}
