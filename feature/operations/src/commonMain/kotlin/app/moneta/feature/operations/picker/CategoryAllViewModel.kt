package app.moneta.feature.operations.picker

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.feature.operations.picker.logic.CategoryNode
import app.moneta.feature.operations.picker.logic.CategoryTree
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

internal data class CategoryAllState(
    val isLoading: Boolean = true,
    val query: String = "",
    val nodes: List<CategoryNode> = emptyList(),
    /** Income mode only: expense categories chosen for a refund; empty otherwise. */
    val refundNodes: List<CategoryNode> = emptyList(),
    /** All of them, whatever the search and the kinds: the money of a group counts them. */
    val categories: List<Category> = emptyList(),
    /** Parents the user opened by hand; a search match opens its parent on its own. */
    val expanded: Set<CategoryId> = emptySet(),
)

internal class CategoryAllViewModel(
    categories: CategoryRepository,
    mode: CategoryPickMode,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val expanded = MutableStateFlow<Set<CategoryId>>(emptySet())
    private val refundKinds = if (mode == CategoryPickMode.Income) setOf(CategoryKind.EXPENSE) else emptySet()
    private val allowedKinds = when (mode) {
        CategoryPickMode.Expense, CategoryPickMode.TransferOptional -> setOf(CategoryKind.EXPENSE, CategoryKind.BOTH)
        CategoryPickMode.Income -> setOf(CategoryKind.INCOME, CategoryKind.BOTH)
    }

    val state: StateFlow<CategoryAllState> = combine(
        categories.observeCategories(includeArchived = true),
        query,
        expanded,
    ) { list, text, opened ->
        CategoryAllState(
            isLoading = false,
            query = text,
            nodes = CategoryTree.build(list, allowedKinds, text),
            refundNodes = if (refundKinds.isEmpty()) emptyList() else CategoryTree.build(list, refundKinds, text),
            categories = list,
            expanded = opened,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), CategoryAllState())

    fun setQuery(text: String) {
        query.value = text
    }

    fun toggle(id: CategoryId) {
        expanded.update { if (id in it) it - id else it + id }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
