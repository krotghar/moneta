package app.moneta.feature.categories.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagId
import app.moneta.feature.categories.logic.CategoryMessages
import app.moneta.feature.categories.logic.DirectoryRow
import app.moneta.feature.categories.logic.DirectoryRows
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth

data class DirectoryState(
    val isLoading: Boolean = true,
    /** The rows of the table: the archived categories only while the archive is open. */
    val rows: List<DirectoryRow> = emptyList(),
    /** Every category and tag by its row key. */
    val items: Map<String, DirectoryRow> = emptyMap(),
    val recurringCounts: Map<CategoryId, Int> = emptyMap(),
    /** Categories the repository has refused to delete. */
    val refused: Set<CategoryId> = emptySet(),
    val today: LocalDate? = null,
) {
    val categories: List<DirectoryRow.CategoryItem> get() = items.values.filterIsInstance<DirectoryRow.CategoryItem>()

    fun canDelete(item: DirectoryRow.CategoryItem): Boolean {
        val id = item.category.id
        return item.operationCount == 0 && id !in refused && (recurringCounts[id] ?: 0) == 0 &&
            categories.none { it.category.parentId == id }
    }
}

/** «Категории и метки» of a wide window: the table and the actions of its cards. */
@OptIn(ExperimentalCoroutinesApi::class)
class DirectoryViewModel(
    categories: CategoryRepository,
    operations: OperationRepository,
    tags: TagRepository,
    recurring: RecurringOperationRepository,
    budget: BudgetRepository,
    today: TodaySource,
    private val edits: DirectoryEdits,
) : ViewModel() {
    private val archiveOpen = MutableStateFlow(false)
    private val refused = MutableStateFlow<Set<CategoryId>>(emptySet())
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    private val month = today.observeToday().distinctUntilChanged().flatMapLatest { day ->
        budget.observeAllocations(day.yearMonth, day.yearMonth).map { day to it }
    }

    private val content = combine(
        categories.observeCategories(includeArchived = true),
        operations.observeOperations(),
        tags.observeTags(includeArchived = true),
        month,
    ) { categoryList, operationList, tagList, (day, allocations) ->
        day to DirectoryRows.build(categoryList, operationList, tagList, allocations, day, archiveOpen = true)
    }

    private val recurringCounts = recurring.observeRecurringOperations().map { rules ->
        rules.mapNotNull { it.details.categoryId() }.groupingBy { it }.eachCount()
    }

    val state: StateFlow<DirectoryState> = combine(content, recurringCounts, archiveOpen, refused) { (day, all), counts, open, notDeletable ->
        val archive = all.indexOfFirst { it.key == DirectoryRows.ARCHIVE_KEY }
        val rows = if (open || archive < 0) {
            all
        } else {
            all.take(archive) + (all[archive] as DirectoryRow.Header).copy(open = false)
        }
        DirectoryState(
            isLoading = false,
            rows = rows,
            items = all.filter { it !is DirectoryRow.Header }.associateBy { it.key },
            recurringCounts = counts,
            refused = notDeletable,
            today = day,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), DirectoryState())

    fun toggleArchive() {
        archiveOpen.update { !it }
    }

    /** [onEnd] of this and the writes below learns whether it is done; a refusal comes with [messages]. */
    fun deleteCategory(id: CategoryId, onEnd: (Boolean) -> Unit = {}) = action(
        { error ->
            // Something the table does not count refers to it (a budget allocation, a goal): offer the archive.
            if (error is DomainException.Conflict) refused.update { it + id }
            CategoryMessages.deleteCategory(error)
        },
        onEnd,
    ) {
        edits.deleteCategory(id)
        true
    }

    fun archive(id: CategoryId, onEnd: (Boolean) -> Unit = {}) = action({ CategoryMessages.saveCategory(it, hasParent = false) }, onEnd) {
        edits.archiveCategory(id).also { if (!it) messageChannel.send(CategoryMessages.RELEASE_FAILED) }
    }

    fun unarchive(id: CategoryId, onEnd: (Boolean) -> Unit = {}) = action({ CategoryMessages.saveCategory(it, hasParent = false) }, onEnd) {
        edits.unarchiveCategory(id)
        true
    }

    fun setTagHidden(id: TagId, hidden: Boolean, onEnd: (Boolean) -> Unit = {}) = action(CategoryMessages::saveTag, onEnd) {
        edits.setTagHidden(id, hidden)
        true
    }

    fun deleteTag(id: TagId, onEnd: (Boolean) -> Unit = {}) = action(CategoryMessages::deleteTag, onEnd) {
        edits.deleteTag(id)
        true
    }

    private fun action(message: (DomainException) -> String, onEnd: (Boolean) -> Unit, block: suspend () -> Boolean) {
        viewModelScope.launch {
            // The write and its undo are one: a screen closed in the middle must not leave the first without the second.
            val done = withContext(NonCancellable) {
                try {
                    block()
                } catch (error: DomainException) {
                    messageChannel.send(message(error))
                    false
                }
            }
            onEnd(done)
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
