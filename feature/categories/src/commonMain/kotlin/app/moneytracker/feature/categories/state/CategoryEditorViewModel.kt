package app.moneytracker.feature.categories.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.core.designsystem.mapping.categoryColorOf
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.feature.categories.logic.CategoryForm
import app.moneytracker.feature.categories.logic.CategoryFormResult
import app.moneytracker.feature.categories.logic.CategoryMessages
import app.moneytracker.feature.categories.logic.DEFAULT_CATEGORY_ICON
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface CategoryEditorState {
    data object Loading : CategoryEditorState
    data object NotFound : CategoryEditorState
    data class Ready(
        val form: CategoryForm,
        val isEdit: Boolean,
        val parents: List<Category>,
        /** A category with subcategories can only stay top-level. */
        val hasChildren: Boolean,
    ) : CategoryEditorState
}

/**
 * Create (`categoryId == null`, optionally with [presetParent]/[presetKind]) or edit a category. The form
 * stays in memory until [save]; the screen leaves on [closed].
 */
class CategoryEditorViewModel(
    private val categories: CategoryRepository,
    private val categoryId: CategoryId?,
    presetParent: CategoryId?,
    presetKind: CategoryKind?,
) : ViewModel() {
    private val form = MutableStateFlow<CategoryForm?>(null)
    private val notFound = MutableStateFlow(false)
    private var originalParentId: CategoryId? = null
    private var originalKind: CategoryKind? = null

    /** Set when a save starts; cleared only if it failed, so a repeat during or after a successful save is ignored. */
    private var saving = false
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    private val closedChannel = Channel<Unit>(Channel.BUFFERED)

    init {
        viewModelScope.launch {
            val all = categories.observeCategories(includeArchived = true).first()
            if (categoryId == null) {
                val parent = all.firstOrNull { it.id == presetParent }
                form.value = CategoryForm(kind = parent?.kind?.takeIf { it != CategoryKind.BOTH } ?: presetKind ?: CategoryKind.EXPENSE, parentId = parent?.id)
            } else {
                val category = all.firstOrNull { it.id == categoryId && !it.isSystem }
                if (category == null) {
                    notFound.value = true
                } else {
                    originalParentId = category.parentId
                    originalKind = category.kind
                    form.value = CategoryForm(
                        name = category.name,
                        kind = category.kind,
                        parentId = category.parentId,
                        colorIndex = categoryColorOf(category.color, category.id).ordinal,
                        icon = category.icon ?: DEFAULT_CATEGORY_ICON,
                        archived = category.archived,
                    )
                }
            }
        }
    }

    val state: StateFlow<CategoryEditorState> = combine(
        form,
        notFound,
        categories.observeCategories(includeArchived = true),
    ) { current, missing, all ->
        when {
            missing -> CategoryEditorState.NotFound
            current == null -> CategoryEditorState.Loading
            else -> CategoryEditorState.Ready(
                form = current,
                isEdit = categoryId != null,
                parents = CategoryForm.parentCandidates(all, current.kind, categoryId, keep = keptParent(current.kind)),
                hasChildren = categoryId != null && all.any { it.parentId == categoryId },
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), CategoryEditorState.Loading)

    val messages: Flow<String> = messageChannel.receiveAsFlow()
    val closed: Flow<Unit> = closedChannel.receiveAsFlow()

    fun setName(value: String) = change { it.copy(name = value) }
    fun setKind(value: CategoryKind) {
        viewModelScope.launch {
            val all = categories.observeCategories(includeArchived = true).first()
            form.update { current ->
                current?.copy(
                    kind = value,
                    parentId = current.parentId.takeIf { id -> id == keptParent(value) || all.any { it.id == id && CategoryForm.isAllowedParent(it, value) } },
                )
            }
        }
    }
    fun setParent(value: CategoryId?) = change { it.copy(parentId = value) }
    fun setColor(index: Int) = change { it.copy(colorIndex = index) }
    fun setIcon(name: String) = change { it.copy(icon = name) }
    fun setArchived(value: Boolean) = change { it.copy(archived = value) }

    fun save() {
        val current = form.value ?: return
        if (saving) return
        saving = true
        viewModelScope.launch {
            val all = categories.observeCategories(includeArchived = true).first()
            when (val result = current.validate(all, categoryId, keptParent(current.kind))) {
                is CategoryFormResult.Invalid -> {
                    saving = false
                    messageChannel.send(result.error.text)
                }
                is CategoryFormResult.Valid -> try {
                    if (categoryId == null) categories.create(result.input) else categories.update(categoryId, result.input)
                    closedChannel.send(Unit)
                } catch (error: DomainException) {
                    saving = false
                    messageChannel.send(CategoryMessages.saveCategory(error, hasParent = current.parentId != null))
                }
            }
        }
    }

    fun delete() {
        val id = categoryId ?: return
        viewModelScope.launch {
            try {
                categories.delete(id)
                closedChannel.send(Unit)
            } catch (error: DomainException) {
                messageChannel.send(CategoryMessages.deleteCategory(error))
            }
        }
    }

    /** The parent the category already has is exempt from the kind check only while the kind stays the original one. */
    private fun keptParent(kind: CategoryKind): CategoryId? = originalParentId.takeIf { kind == originalKind }

    private fun change(transform: (CategoryForm) -> CategoryForm) {
        form.update { it?.let(transform) }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
