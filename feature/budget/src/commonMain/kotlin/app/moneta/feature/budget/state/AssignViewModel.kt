package app.moneta.feature.budget.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.feature.budget.ui.AmountExpression
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth

/** The form «Распределить»: [budget] is counted with everything typed so far. */
internal data class AssignUiState(
    val budget: AllocateUiState.Ready,
    val focus: CategoryId?,
    /** What the focused field shows while it is typed into; `null` — the amount itself. */
    val text: String?,
    val keypadShown: Boolean,
    /** ✓ would write something. */
    val changed: Boolean,
    val lastMonth: BulkChip?,
    val cover: BulkChip?,
) {
    val isLast: Boolean get() = AllocateEditor.isLast(budget.typedRows(), focus)

    /** The amount in the field of [row], without the currency. */
    fun fieldText(row: AllocateRow): String {
        val digits = CurrencyMinorUnits.of(budget.mainCurrency)
        val shown = text?.takeIf { row.categoryId == focus } ?: AllocateEditor.seed(row.allocated, digits)
        return AmountExpression(shown, digits).display()
    }
}

/**
 * The rows of the form. The money of a group itself is changed in its card only, so neither the keypad nor a quick action
 * touches it; a parent with no subcategory in sight is an envelope like any other.
 */
internal fun AllocateUiState.Ready.typedRows(): List<AllocateRow> = items.filterIndexed { index, item ->
    (item as? AllocateRow)?.role != EnvelopeRole.Pool || (items.getOrNull(index + 1) as? AllocateRow)?.role != EnvelopeRole.Child
}.filterIsInstance<AllocateRow>()

/**
 * «Распределить» as a form: nothing is written until the caller saves [typed], so closing it takes everything back. Unlike
 * [AllocateViewModel], which writes every key.
 */
internal class AssignViewModel(
    service: BudgetService,
    categories: CategoryRepository,
    private val month: YearMonth,
) : ViewModel() {
    private data class Input(val focus: CategoryId? = null, val text: String? = null, val keypadShown: Boolean = true)

    private val amounts = MutableStateFlow<Map<CategoryId, Money>>(emptyMap())
    private val input = MutableStateFlow(Input())
    private val messageChannel = Channel<String>(Channel.BUFFERED)

    /** The row typed into, as it was before the first key: the quick actions do not come and go while typing. */
    private val typingBase = MutableStateFlow<AllocateRow?>(null)

    /** Quick actions that could not do all of what they say. */
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    private data class Counted(val typed: Map<CategoryId, Money>, val budget: AllocateUiState.Ready)

    private val counted: StateFlow<Counted?> = combine(
        service.observeTyped(month, amounts),
        service.observeMonth(month.minusMonth()),
        categories.observeCategories(includeArchived = true),
        input.map { it.focus }.distinctUntilChanged(),
    ) { current, previous, categoryList, focus ->
        val pinned = current.typed.keys + setOfNotNull(focus)
        (AllocateUiMapper.allocate(current.snapshot, previous, categoryList, emptyMap(), pinned) as? AllocateUiState.Ready)
            ?.let { Counted(current.typed, it) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The amounts the budget holds: what is typed back to them is no change. */
    private val stored: StateFlow<Map<CategoryId, Money>?> = service.observeMonth(month).map(::allocationsOf)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val state: StateFlow<AssignUiState?> = combine(counted, stored, input, typingBase, amounts) { counted, stored, input, base, amounts ->
        if (counted == null || stored == null) return@combine null
        val rows = counted.budget.typedRows()
        val shown = AllocateBulk.shownRows(rows, base)
        val currency = counted.budget.mainCurrency
        AssignUiState(
            budget = counted.budget,
            focus = input.focus,
            text = input.text,
            keypadShown = input.keypadShown,
            changed = changes(amounts, stored).isNotEmpty(),
            lastMonth = AllocateBulk.lastMonthState(shown, rows, currency, RuDates.prepositional(counted.budget.previousMonth)),
            cover = AllocateBulk.coverState(shown, rows, currency),
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            val rows = counted.filterNotNull().first().budget.typedRows()
            input.update { if (it.focus == null) it.copy(focus = AllocateEditor.startFocus(rows)) else it }
        }
    }

    /** What ✓ has to write. */
    fun typed(): Map<CategoryId, Money> = changes(amounts.value, stored.value.orEmpty())

    fun focus(categoryId: CategoryId) {
        typingBase.value = null
        input.update { if (it.focus == categoryId) it.copy(keypadShown = true) else Input(focus = categoryId) }
    }

    fun hideKeypad() = input.update { it.copy(keypadShown = false) }

    fun press(key: KeypadKey) = type { text, digits, fresh -> AllocateEditor.press(text, key, fresh, digits) }

    fun clear() = type { _, _, _ -> "" }

    /** A quick amount takes the place of the focused one; the next digit replaces it. */
    fun offer(amount: Money) {
        val row = counted.value?.budget?.typedRows()?.firstOrNull { it.categoryId == input.value.focus } ?: return
        if (typingBase.value == null) typingBase.value = row
        amounts.update { it + (row.categoryId to amount) }
        input.update { it.copy(text = null) }
    }

    /** The arrow of the keypad: the next row, or no keypad after the last one. */
    fun next() {
        val rows = counted.value?.budget?.typedRows() ?: return
        when (val done = AllocateEditor.done(rows, input.value.focus)) {
            is AllocateDone.Next -> focus(done.id)
            AllocateDone.HideKeypad -> hideKeypad()
        }
    }

    fun fillAsLastMonth() = runBulk { AllocateBulk.lastMonth(it.typedRows(), it.mainCurrency) }

    fun coverAll() = runBulk { AllocateBulk.coverAll(it.typedRows(), it.free) }

    private fun type(change: (text: String, digits: Int, fresh: Boolean) -> String) {
        val budget = counted.value?.budget ?: return
        val now = input.value
        val row = budget.typedRows().firstOrNull { it.categoryId == now.focus } ?: return
        val digits = CurrencyMinorUnits.of(budget.mainCurrency)
        val before = now.text ?: AllocateEditor.seed(amounts.value[row.categoryId] ?: row.allocated, digits)
        val text = change(before, digits, now.text == null)
        if (typingBase.value == null) typingBase.value = row
        input.value = now.copy(text = text)
        AllocateEditor.valueToSave(text, digits)?.let { minor ->
            amounts.update { it + (row.categoryId to Money(minor, budget.mainCurrency)) }
        }
    }

    private fun runBulk(plan: (AllocateUiState.Ready) -> AllocatePlan) {
        viewModelScope.launch {
            // Counted without the last key, the plan would cover what is covered already.
            val budget = counted.filterNotNull().first { it.typed == amounts.value }.budget
            val made = plan(budget)
            if (made.added != made.wanted) messageChannel.send(AllocateBulk.doneText(made))
            if (made.isEmpty) return@launch
            typingBase.value = null
            input.update { it.copy(text = null) }
            amounts.update { it + made.after }
        }
    }

    private fun changes(amounts: Map<CategoryId, Money>, stored: Map<CategoryId, Money>): Map<CategoryId, Money> =
        amounts.filter { (categoryId, amount) -> amount != (stored[categoryId] ?: Money.zero(amount.currency)) }

    private fun allocationsOf(snapshot: BudgetSnapshot): Map<CategoryId, Money> =
        ((snapshot as? BudgetSnapshot.Ready)?.month as? BudgetMonth.Active)
            ?.envelopes?.associate { it.categoryId to it.allocated.total }.orEmpty()
}
