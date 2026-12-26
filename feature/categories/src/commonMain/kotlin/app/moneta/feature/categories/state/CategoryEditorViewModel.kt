package app.moneta.feature.categories.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.mapping.categoryColorOf
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.EnvelopeRelease
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.categories.logic.CategoryForm
import app.moneta.feature.categories.logic.CategoryFormError
import app.moneta.feature.categories.logic.CategoryFormResult
import app.moneta.feature.categories.logic.CategoryMessages
import app.moneta.feature.categories.logic.PLACEHOLDER_ICON
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf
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
        /**
         * An edited category nothing refers to: no subcategories, operations or recurring operations, and the
         * repository did not refuse the deletion in this session of the screen. Always `false` for a new one.
         */
        val canDelete: Boolean,
        /**
         * Whether the screen offers «Удалить категорию»: for an edited category that can be deleted, or that is not
         * archived yet (the dialog then offers the archive). An archived category that cannot be deleted has nothing to offer.
         */
        val canOfferDelete: Boolean,
        /** Recurring operations of the edited category; they stay in the budget as expected after it is archived. */
        val recurringCount: Int,
    ) : CategoryEditorState
}

/** The answer to [CategoryEditorViewModel.submit]. */
sealed interface CategoryOutcome {
    data class Saved(val id: CategoryId) : CategoryOutcome
    /** [field] is [CategoryEditorViewModel.NAME_FIELD] or [CategoryEditorViewModel.PARENT_FIELD]. */
    data class Invalid(val field: String, val text: String) : CategoryOutcome
    data class Failed(val text: String) : CategoryOutcome
}

/**
 * Create (`categoryId == null`, optionally with [presetParent]/[presetKind]) or edit a category. The form
 * stays in memory until [save] or [submit]; the screen leaves on [closed].
 */
class CategoryEditorViewModel(
    private val categories: CategoryRepository,
    operations: OperationRepository,
    recurring: RecurringOperationRepository,
    private val categoryId: CategoryId?,
    presetParent: CategoryId?,
    presetKind: CategoryKind?,
    /** Gives the envelope money back to «Свободные» when the category gets archived. */
    private val release: EnvelopeRelease = EnvelopeRelease.None,
) : ViewModel() {
    private val form = MutableStateFlow<CategoryForm?>(null)
    private val initial = MutableStateFlow<CategoryForm?>(null)
    private val notFound = MutableStateFlow(false)
    /** Id of the edited category, or of the new one once it is written. */
    private var writtenId: CategoryId? = categoryId
    private var written = false
    private var originalParentId: CategoryId? = null
    private var originalKind: CategoryKind? = null
    private var originalArchived = false
    private val deleteRefused = MutableStateFlow(false)
    private val recurringCount: Flow<Int> = if (categoryId == null) {
        flowOf(0)
    } else {
        recurring.observeRecurringOperations().map { list -> list.count { it.details.categoryId() == categoryId } }
    }
    /** Whether anything refers to the category, and how many recurring operations of it there are. */
    private val usage: Flow<Pair<Boolean, Int>> = if (categoryId == null) {
        flowOf(false to 0)
    } else {
        combine(operations.observeOperations(OperationFilter(categoryId = categoryId)), recurringCount) { operationList, count ->
            (operationList.isNotEmpty() || count > 0) to count
        }
    }

    /** Set while a save runs and left set by a successful archiving, so a repeat meanwhile is ignored. */
    private var saving = false
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    private val closedChannel = Channel<Unit>(Channel.BUFFERED)

    init {
        viewModelScope.launch {
            val all = categories.observeCategories(includeArchived = true).first()
            if (categoryId == null) {
                val parent = all.firstOrNull { it.id == presetParent }
                load(CategoryForm(kind = parent?.kind?.takeIf { it != CategoryKind.BOTH } ?: presetKind ?: CategoryKind.EXPENSE, parentId = parent?.id))
            } else {
                val category = all.firstOrNull { it.id == categoryId && !it.isSystem }
                if (category == null) {
                    notFound.value = true
                } else {
                    originalParentId = category.parentId
                    originalKind = category.kind
                    originalArchived = category.archived
                    load(
                        CategoryForm(
                            name = category.name,
                            kind = category.kind,
                            parentId = category.parentId,
                            colorIndex = categoryColorOf(category.color, category.id).ordinal,
                            icon = category.icon?.takeUnless { category.parentId != null && it == PLACEHOLDER_ICON },
                            archived = category.archived,
                        ),
                    )
                }
            }
        }
    }

    val state: StateFlow<CategoryEditorState> = combine(
        form,
        notFound,
        categories.observeCategories(includeArchived = true),
        usage,
        deleteRefused,
    ) { current, missing, all, (isReferenced, recurringRules), refused ->
        when {
            missing -> CategoryEditorState.NotFound
            current == null -> CategoryEditorState.Loading
            else -> {
                val hasChildren = categoryId != null && all.any { it.parentId == categoryId }
                val canDelete = categoryId != null && !hasChildren && !isReferenced && !refused
                CategoryEditorState.Ready(
                    form = current,
                    isEdit = categoryId != null,
                    parents = CategoryForm.parentCandidates(all, current.kind, categoryId, keep = keptParent(current.kind)),
                    hasChildren = hasChildren,
                    canDelete = canDelete,
                    canOfferDelete = categoryId != null && (canDelete || !originalArchived),
                    recurringCount = recurringRules,
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), CategoryEditorState.Loading)

    /** Whether the form differs from what was opened or last written. */
    val dirty: StateFlow<Boolean> = combine(form, initial) { current, start -> current != start }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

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
    fun setIcon(name: String) = change { it.copy(icon = if (it.parentId != null && it.icon == name) null else name) }
    fun setArchived(value: Boolean) = change { it.copy(archived = value) }

    fun save() {
        if (written) return
        submit { outcome ->
            when (outcome) {
                is CategoryOutcome.Saved -> closedChannel.trySend(Unit)
                is CategoryOutcome.Invalid -> messageChannel.trySend(outcome.text)
                is CategoryOutcome.Failed -> messageChannel.trySend(outcome.text)
            }
        }
    }

    /** Writes the form and answers once; a call while the previous one runs is ignored without an answer. */
    fun submit(onResult: (CategoryOutcome) -> Unit) {
        val current = form.value ?: return
        if (saving) return
        saving = true
        viewModelScope.launch {
            val outcome = write(current)
            saving = false
            onResult(outcome)
        }
    }

    private suspend fun write(current: CategoryForm): CategoryOutcome {
        val all = categories.observeCategories(includeArchived = true).first()
        val id = writtenId
        val input = when (val result = current.validate(all, id, keptParent(current.kind))) {
            is CategoryFormResult.Invalid -> {
                val field = if (result.error == CategoryFormError.NoName) NAME_FIELD else PARENT_FIELD
                return CategoryOutcome.Invalid(field, result.error.text)
            }
            is CategoryFormResult.Valid -> result.input
        }
        return try {
            if (id != null && !originalArchived && input.archived && !releaseEnvelope(id)) {
                return CategoryOutcome.Failed(CategoryMessages.RELEASE_FAILED)
            }
            val saved = if (id == null) categories.create(input) else id.also { categories.update(it, input) }
            writtenId = saved
            written = true
            originalParentId = input.parentId
            originalKind = input.kind
            originalArchived = input.archived
            val stored = current.copy(name = input.name)
            initial.value = stored
            form.update { if (it == current) stored else it }
            CategoryOutcome.Saved(saved)
        } catch (error: DomainException) {
            CategoryOutcome.Failed(CategoryMessages.saveCategory(error, hasParent = current.parentId != null))
        }
    }

    fun delete() {
        val id = categoryId ?: return
        viewModelScope.launch {
            try {
                categories.delete(id)
                closedChannel.send(Unit)
            } catch (error: DomainException.Conflict) {
                // Something the screen cannot see refers to the category (a budget allocation, a goal): offer the archive.
                deleteRefused.value = true
                messageChannel.send(CategoryMessages.deleteCategory(error))
            } catch (error: DomainException) {
                messageChannel.send(CategoryMessages.deleteCategory(error))
            }
        }
    }

    /** Archives the category as it is saved; what is typed in the form and not saved is not applied. */
    fun archive() {
        val id = categoryId ?: return
        if (saving) return
        saving = true
        viewModelScope.launch {
            val category = categories.observeCategory(id).first()
            if (category == null) {
                saving = false
                return@launch
            }
            try {
                if (!category.archived && !releaseEnvelope(id)) {
                    messageChannel.send(CategoryMessages.RELEASE_FAILED)
                    saving = false
                    return@launch
                }
                categories.update(id, CategoryInput(category.parentId, category.name, category.kind, true, category.color, category.icon))
                closedChannel.send(Unit)
            } catch (error: DomainException) {
                saving = false
                messageChannel.send(CategoryMessages.saveCategory(error, hasParent = category.parentId != null))
            }
        }
    }

    /** `false` when the money could not be returned: the category is then not archived. */
    private suspend fun releaseEnvelope(id: CategoryId): Boolean = try {
        release.releaseToFree(id)
        true
    } catch (error: DomainException) {
        false
    }

    /** The parent the category already has is exempt from the kind check only while the kind stays the original one. */
    private fun keptParent(kind: CategoryKind): CategoryId? = originalParentId.takeIf { kind == originalKind }

    private fun load(value: CategoryForm) {
        initial.value = value
        form.value = value
    }

    private fun change(transform: (CategoryForm) -> CategoryForm) {
        form.update { it?.let(transform) }
    }

    companion object {
        const val NAME_FIELD = "name"
        const val PARENT_FIELD = "parent"
        private const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
