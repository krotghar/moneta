package app.moneytracker.feature.categories.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.core.model.tag.Tag
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.model.tag.TagInput
import app.moneytracker.feature.categories.logic.CategoriesTree
import app.moneytracker.feature.categories.logic.CategoryGroup
import app.moneytracker.feature.categories.logic.CategoryChild
import app.moneytracker.feature.categories.logic.CategoryMessages
import app.moneytracker.feature.categories.logic.CategorySegment
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TagEntry(val id: TagId, val name: String, val archived: Boolean, val operationCount: Int)

data class CategoriesState(
    val isLoading: Boolean = true,
    val segment: CategorySegment = CategorySegment.Expenses,
    val groups: List<CategoryGroup> = emptyList(),
    val archived: List<CategoryChild> = emptyList(),
    val expanded: Set<CategoryId> = emptySet(),
    val archiveOpen: Boolean = false,
    val tags: List<TagEntry> = emptyList(),
)

class CategoriesViewModel(
    categories: CategoryRepository,
    operations: OperationRepository,
    private val tags: TagRepository,
    initialSegment: CategorySegment,
) : ViewModel() {
    private val segment = MutableStateFlow(initialSegment)
    private val expanded = MutableStateFlow<Set<CategoryId>>(emptySet())
    private val archiveOpen = MutableStateFlow(false)
    private val messageChannel = Channel<String>(Channel.BUFFERED)

    private val content: Flow<Triple<List<app.moneytracker.core.model.category.Category>, List<Operation>, List<Tag>>> = combine(
        categories.observeCategories(includeArchived = true),
        operations.observeOperations(),
        tags.observeTags(includeArchived = true),
    ) { categoryList, operationList, tagList -> Triple(categoryList, operationList, tagList) }

    val state: StateFlow<CategoriesState> = combine(content, segment, expanded, archiveOpen) { data, current, opened, archiveShown ->
        val (categoryList, operationList, tagList) = data
        val tree = CategoriesTree.build(categoryList, operationList, current)
        val tagCounts = operationList.flatMap { it.tagIds }.groupingBy { it }.eachCount()
        CategoriesState(
            isLoading = false,
            segment = current,
            groups = tree.groups,
            archived = tree.archived,
            expanded = opened,
            archiveOpen = archiveShown,
            tags = tagList
                .sortedBy { it.name.lowercase() }
                .map { TagEntry(it.id, it.name, it.archived, tagCounts[it.id] ?: 0) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), CategoriesState(segment = initialSegment))

    val messages: Flow<String> = messageChannel.receiveAsFlow()

    fun setSegment(value: CategorySegment) {
        segment.value = value
    }

    fun toggle(id: CategoryId) {
        expanded.update { if (id in it) it - id else it + id }
    }

    fun toggleArchive() {
        archiveOpen.update { !it }
    }

    fun createTag(name: String) = tagAction(CategoryMessages::saveTag) { tags.create(TagInput(name.trim(), archived = false)) }

    fun renameTag(id: TagId, name: String) = tagAction(CategoryMessages::saveTag) {
        val archived = state.value.tags.firstOrNull { it.id == id }?.archived ?: false
        tags.update(id, TagInput(name.trim(), archived))
    }

    fun setTagArchived(id: TagId, archived: Boolean) = tagAction(CategoryMessages::saveTag) {
        val name = state.value.tags.firstOrNull { it.id == id }?.name ?: return@tagAction
        tags.update(id, TagInput(name, archived))
    }

    fun deleteTag(id: TagId) = tagAction(CategoryMessages::deleteTag) { tags.delete(id) }

    private fun tagAction(message: (DomainException) -> String, action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (error: DomainException) {
                messageChannel.send(message(error))
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
