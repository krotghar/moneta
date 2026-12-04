package app.moneta.core.model.common

import app.moneta.core.model.category.CategoryId

/** Gives the money of a category's budget envelope back to «Свободные»; used when the category is archived. */
interface EnvelopeRelease {
    suspend fun releaseToFree(categoryId: CategoryId)

    companion object {
        val None: EnvelopeRelease = object : EnvelopeRelease {
            override suspend fun releaseToFree(categoryId: CategoryId) = Unit
        }
    }
}
