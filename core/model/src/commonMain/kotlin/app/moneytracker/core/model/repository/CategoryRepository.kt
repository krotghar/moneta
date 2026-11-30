package app.moneytracker.core.model.repository

import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.common.ExternalRef
import kotlinx.coroutines.flow.Flow

interface CategoryRepository {
    /** Includes the system "uncategorized" category. */
    fun observeCategories(includeArchived: Boolean = true): Flow<List<Category>>
    fun observeCategory(id: CategoryId): Flow<Category?>
    suspend fun create(input: CategoryInput, externalRef: ExternalRef? = null): CategoryId
    suspend fun update(id: CategoryId, input: CategoryInput)
    suspend fun delete(id: CategoryId)
    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findByExternalRef(ref: ExternalRef): Category?
}
