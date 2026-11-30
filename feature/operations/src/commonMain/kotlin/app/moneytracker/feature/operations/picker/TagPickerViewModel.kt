package app.moneytracker.feature.operations.picker

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.model.tag.TagInput
import app.moneytracker.feature.operations.picker.logic.CreateRule
import app.moneytracker.feature.operations.picker.logic.TagItem
import app.moneytracker.feature.operations.picker.logic.TagStats
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

internal data class TagPickerState(
    val isLoading: Boolean = true,
    val query: String = "",
    /** Chosen tags in the order the tags are listed; a tag deleted meanwhile is not shown. */
    val selected: List<TagItem> = emptyList(),
    val items: List<TagItem> = emptyList(),
    val selectedIds: Set<TagId> = emptySet(),
    val createName: String? = null,
)

internal class TagPickerViewModel(
    private val tags: TagRepository,
    operations: OperationRepository,
    initial: Set<TagId>,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val selection = MutableStateFlow(initial)
    private val messageChannel = Channel<String>(Channel.BUFFERED)

    /** A second tap on «Создать» while the first one is still being saved is ignored. */
    private var creating = false

    val state: StateFlow<TagPickerState> = combine(
        tags.observeTags(includeArchived = true),
        operations.observeOperations(),
        query,
        selection,
    ) { tagList, operationList, text, chosen ->
        val counted = TagStats.build(tagList.map { it.copy(archived = false) }, operationList)
        val visibleItems = TagStats.build(tagList, operationList)
        TagPickerState(
            isLoading = false,
            query = text,
            selected = counted.filter { it.id in chosen },
            items = TagStats.filter(visibleItems, text),
            selectedIds = chosen,
            createName = text.trim().takeIf { CreateRule.canCreate(text, tagList.map { it.name }) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), TagPickerState())

    val messages: Flow<String> = messageChannel.receiveAsFlow()

    fun setQuery(text: String) {
        query.value = text
    }

    fun toggle(id: TagId) {
        selection.update { if (id in it) it - id else it + id }
    }

    /** Takes an existing tag with this name or makes a new one, and marks it chosen. */
    suspend fun create(name: String) {
        if (creating) return
        creating = true
        val clean = name.trim()
        try {
            val id = tags.findByName(clean) ?: tags.create(TagInput(clean, archived = false))
            selection.update { it + id }
            query.value = ""
        } catch (error: DomainException.InvalidInput) {
            messageChannel.send(ENTER_NAME_MESSAGE)
        } finally {
            creating = false
        }
    }

    fun result(): Set<TagId> = selection.value

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
