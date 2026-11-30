package app.moneytracker.feature.operations.picker.logic

import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.tag.Tag
import app.moneytracker.core.model.tag.TagId

internal data class TagItem(val id: TagId, val name: String, val count: Int)

internal object TagStats {
    /** Not archived tags by name with the number of operations that carry them. */
    fun build(tags: List<Tag>, operations: List<Operation>): List<TagItem> {
        val counts = operations.flatMap { it.tagIds }.groupingBy { it }.eachCount()
        return tags
            .filter { !it.archived }
            .sortedBy { it.name.lowercase() }
            .map { TagItem(it.id, it.name, counts[it.id] ?: 0) }
    }

    fun filter(items: List<TagItem>, query: String): List<TagItem> {
        val needle = query.trim()
        return if (needle.isEmpty()) items else items.filter { it.name.contains(needle, ignoreCase = true) }
    }
}
