package app.moneta.feature.operations.entry.logic

import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId

/** Order of the quick category tiles of the entry screen. */
internal object CategoryGrid {
    /**
     * The tiles of [slots] places: categories [likely] for the typed amount first, then the [selected] one when it
     * would not be shown otherwise, then the usual order of [ranked].
     */
    fun order(ranked: List<Category>, likely: List<CategoryId>, selected: Category?, slots: Int): List<Category> {
        val rankedById = ranked.associateBy { it.id }
        val likelyCategories = likely.mapNotNull { rankedById[it] }
        val likelyIds = likelyCategories.map { it.id }.toSet()
        val rest = ranked.filter { it.id !in likelyIds }
        val filler = rest.take(slots - minOf(likelyCategories.size, slots))
        if (selected == null ||
            likelyCategories.take(slots).any { it.id == selected.id } ||
            filler.any { it.id == selected.id }
        ) {
            return (likelyCategories + rest).take(slots)
        }
        return (likelyCategories.take(slots - 1) + selected + rest.filter { it.id != selected.id }).take(slots)
    }
}
