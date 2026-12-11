package app.moneta.feature.budget.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.Money
import app.moneta.core.model.repository.CategoryRepository
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth

/**
 * Step-by-step allocation: every typed amount goes to the budget at once. Amounts live as drafts until the budget
 * reports them back; one writer saves them one by one, the last value of an envelope wins.
 */
class AllocateViewModel(
    private val service: BudgetService,
    categories: CategoryRepository,
    private val month: YearMonth,
) : ViewModel() {
    private val drafts = MutableStateFlow<Map<CategoryId, Draft>>(emptyMap())
    private var shown: Map<CategoryId, Money> = emptyMap()
    private val pinned = MutableStateFlow<CategoryId?>(null)
    private val keypad = MutableStateFlow(true)

    /**
     * The envelope under the focus while the screen is open. The screen leaves the composition when another route is
     * opened from it and comes back with this view model, so it restores the focus from here.
     */
    val focus: CategoryId? get() = pinned.value

    /** Whether the keypad is shown; like [focus], kept for the screen coming back. */
    val keypadShown: Boolean get() = keypad.value

    /** Every value typed per envelope while the screen is open: what is not in it came from outside. */
    private val typed = MutableStateFlow<Map<CategoryId, Set<Money>>>(emptyMap())
    private val errorChannel = Channel<DomainException>(Channel.BUFFERED)

    val state: StateFlow<AllocateUiState> = combine(
        service.observeMonth(month).onEach(::reconcile),
        service.observeMonth(month.minusMonth()),
        categories.observeCategories(includeArchived = true),
        combine(drafts.map { all -> all.mapValues { it.value.value } }.distinctUntilChanged(), pinned, typed, ::Editing),
    ) { current, previous, categoryList, editing ->
        AllocateUiMapper.allocate(current, previous, categoryList, editing.drafts, setOfNotNull(editing.focus), editing.typed)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), AllocateUiState.Loading)

    /** Rejected writes, e.g. a month before the budget start. */
    val errors: Flow<DomainException> = errorChannel.receiveAsFlow()

    init {
        viewModelScope.launch { writeDrafts() }
    }

    /** The envelope under the focus stays in the list while the screen is open, even when it is empty. */
    fun pin(categoryId: CategoryId?) {
        pinned.value = categoryId
        if (categoryId == null) {
            typed.value = emptyMap()
            keypad.value = true
        }
    }

    fun setKeypadShown(shown: Boolean) {
        keypad.value = shown
    }

    /** Ignored until the screen is loaded: the main currency is not known before. */
    fun setAllocated(categoryId: CategoryId, amountMinor: Long) {
        val ready = state.value as? AllocateUiState.Ready ?: return
        val value = Money(amountMinor, ready.mainCurrency)
        val row = ready.rows.firstOrNull { it.categoryId == categoryId }
        // The row already shows it and nothing is typed: e.g. «+» after a finished amount.
        if (row != null && !row.pending && row.allocated == value) return
        typed.update { it + (categoryId to it[categoryId].orEmpty() + value) }
        drafts.update { AllocateDrafts.put(it, categoryId, value, shown[categoryId] ?: Money.zero(ready.mainCurrency)) }
    }

    /**
     * Writes several envelopes at once, e.g. a quick action or its «Вернуть»; the values go the same way as typed
     * ones. Ignored until the screen is loaded.
     */
    fun setAll(values: Map<CategoryId, Money>) {
        val ready = state.value as? AllocateUiState.Ready ?: return
        for ((categoryId, value) in values) {
            typed.update { it + (categoryId to it[categoryId].orEmpty() + value) }
            drafts.update { AllocateDrafts.put(it, categoryId, value, shown[categoryId] ?: Money.zero(ready.mainCurrency)) }
        }
    }

    private suspend fun writeDrafts() {
        while (true) {
            val (categoryId, draft) = drafts.first { all -> all.any { !it.value.written } }.entries.first { !it.value.written }
            try {
                service.setAllocated(categoryId, month, draft.value)
                drafts.update { AllocateDrafts.markWritten(it, categoryId, draft.value) }
            } catch (error: DomainException) {
                drafts.update { it - categoryId }
                errorChannel.send(error)
            }
        }
    }

    private fun reconcile(snapshot: BudgetSnapshot) {
        val active = (snapshot as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active ?: return
        shown = active.envelopes.associate { it.categoryId to it.allocated.total }
        drafts.update { AllocateDrafts.reconcile(it, shown) }
    }

    private class Editing(val drafts: Map<CategoryId, Money>, val focus: CategoryId?, val typed: Map<CategoryId, Set<Money>>)
}
