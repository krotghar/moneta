package app.moneytracker.feature.operations.picker.logic

import app.moneytracker.core.designsystem.mapping.CategoryVisual
import app.moneytracker.core.designsystem.mapping.categoryVisualOf
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind

internal data class CategoryNode(
    val parent: Category,
    val children: List<Category>,
    /** Names of the subcategories separated by commas, or «без подкатегорий». */
    val subtitle: String,
    /** A search matched a subcategory, so the parent is shown opened. */
    val expanded: Boolean,
    /** Icon and color of the parent and of each shown subcategory (the subcategory takes its parent's color). */
    val visuals: Map<CategoryId, CategoryVisual>,
)

internal object CategoryTree {
    const val NO_CHILDREN = "без подкатегорий"

    fun build(categories: List<Category>, allowedKinds: Set<CategoryKind>, query: String): List<CategoryNode> {
        val byId = categories.associateBy { it.id }
        val usable = categories.filter { !it.isSystem && !it.archived && it.kind in allowedKinds }
        val usableIds = usable.map { it.id }.toSet()
        val childrenByParent = usable.filter { it.parentId in usableIds }.groupBy { it.parentId }
        val needle = query.trim()
        return usable
            // A subcategory whose parent is archived or of another kind is shown as a top-level category.
            .filter { it.parentId == null || it.parentId !in usableIds }
            .sortedBy { it.name.lowercase() }
            .mapNotNull { parent ->
                val children = childrenByParent[parent.id].orEmpty().sortedBy { it.name.lowercase() }
                val matchedChildren = if (needle.isEmpty()) emptyList() else children.filter { it.name.contains(needle, ignoreCase = true) }
                val parentMatches = needle.isEmpty() || parent.name.contains(needle, ignoreCase = true)
                if (!parentMatches && matchedChildren.isEmpty()) return@mapNotNull null
                val shownChildren = if (parentMatches) children else matchedChildren
                CategoryNode(
                    parent = parent,
                    children = shownChildren,
                    subtitle = if (children.isEmpty()) NO_CHILDREN else children.joinToString(", ") { it.name },
                    expanded = matchedChildren.isNotEmpty(),
                    visuals = (listOf(parent) + shownChildren).associate { it.id to categoryVisualOf(it, byId) },
                )
            }
    }
}
