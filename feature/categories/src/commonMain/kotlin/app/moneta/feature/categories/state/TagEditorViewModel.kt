package app.moneta.feature.categories.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagId
import app.moneta.feature.categories.logic.CategoryMessages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface TagEditorState {
    data object Loading : TagEditorState
    data object NotFound : TagEditorState
    data class Ready(val name: String) : TagEditorState
}

/** The answer to [TagEditorViewModel.submit]. */
sealed interface TagOutcome {
    data class Saved(val id: TagId) : TagOutcome
    data class Invalid(val field: String, val text: String) : TagOutcome
    data class Failed(val text: String) : TagOutcome
}

/** The form of a new (`tagId == null`) or an existing tag. */
class TagEditorViewModel(
    private val tags: TagRepository,
    tagId: TagId?,
    private val edits: DirectoryEdits,
) : ViewModel() {
    private val form = MutableStateFlow<TagEditorState>(TagEditorState.Loading)
    private val initial = MutableStateFlow("")
    private var writtenId = tagId
    private val writing = Mutex()

    val state: StateFlow<TagEditorState> = form

    val dirty: StateFlow<Boolean> = combine(form, initial) { current, start -> current is TagEditorState.Ready && current.name != start }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        if (tagId == null) {
            form.value = TagEditorState.Ready("")
        } else {
            viewModelScope.launch {
                val tag = tags.observeTags(includeArchived = true).first().firstOrNull { it.id == tagId }
                if (tag == null) {
                    form.value = TagEditorState.NotFound
                } else {
                    initial.value = tag.name
                    form.value = TagEditorState.Ready(tag.name)
                }
            }
        }
    }

    fun setName(value: String) {
        if (form.value is TagEditorState.Ready) form.value = TagEditorState.Ready(value)
    }

    /** Writes a changed name. Every call is answered once; calls made while a write runs wait for it. */
    fun submit(onResult: (TagOutcome) -> Unit) {
        val current = form.value as? TagEditorState.Ready ?: return onResult(TagOutcome.Failed(TAG_GONE))
        viewModelScope.launch { onResult(writing.withLock { write(current) }) }
    }

    private suspend fun write(current: TagEditorState.Ready): TagOutcome {
        val name = current.name.trim()
        if (name.isEmpty()) return TagOutcome.Invalid(NAME_FIELD, CategoryMessages.ENTER_NAME)
        return try {
            val id = writtenId
            val saved = if (id == null) {
                edits.createTag(name)
            } else {
                // An untouched name is not written over one changed meanwhile.
                if (current.name != initial.value) edits.renameTag(id, name)
                id
            }
            writtenId = saved
            initial.value = name
            if (form.value == current) form.value = TagEditorState.Ready(name)
            TagOutcome.Saved(saved)
        } catch (error: DomainException) {
            TagOutcome.Failed(CategoryMessages.saveTag(error))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            TagOutcome.Failed(CategoryMessages.NOT_SAVED)
        }
    }

    companion object {
        const val NAME_FIELD = "name"
        private const val TAG_GONE = "Метка уже удалена"
    }
}
