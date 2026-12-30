package app.moneta.feature.operations.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.feature.operations.entry.EntryUiState
import app.moneta.feature.operations.entry.EntryViewModel
import app.moneta.feature.operations.entry.debt.DebtEntryUiState
import app.moneta.feature.operations.entry.debt.DebtEntryViewModel
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.picker.CategoryPickMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate

/** What the entry sheet needs of the form in it: an operation or a debt. */
internal interface SheetForm {
    val bar: Flow<IosEntryBar?>
    val messages: Flow<String>
    val closed: Flow<Unit>

    /** What is left in the envelopes, by the text of the id. */
    val left: Flow<Map<String, Money>>
    val categoryMode: CategoryPickMode
    val categoryId: CategoryId?

    /** Probe; a debt has only the entry as it was. */
    val look: IosEntryLook get() = IosEntryLook.Current

    fun selectCategory(id: CategoryId)
    fun save()
    fun onKey(key: KeypadKey)
    fun clearAmount()
    fun setDate(date: LocalDate)

    @Composable
    fun Content(link: ScrollLink, onStep: (EntryStep) -> Unit)
}

internal class OperationForm(val model: EntryViewModel) : SheetForm {
    override val look = IosEntryLook.chosen()
    val input = if (look == IosEntryLook.Native) AmountInputs(model) else null
    val ready: EntryUiState.Ready? get() = model.state.value as? EntryUiState.Ready

    override val bar = combine(model.state, model.edited, model.saving) { state, edited, saving ->
        (state as? EntryUiState.Ready)?.let {
            IosEntryBar(it.title, it.dateChip, IosDay(it.date), it.lastDay?.let(::IosDay), it.isEdit, it.canSave, it.keypadVisible, edited, saving, doneLabel(it.post != null, it.futureNote != null), look)
        }
    }
    override val messages get() = model.messages
    override val closed get() = model.closed
    override val left = model.state.map { (it as? EntryUiState.Ready)?.envelopes.orEmpty() }
    override val categoryMode
        get() = when (ready?.categoryMode) {
            CategoryMode.Income -> CategoryPickMode.Income
            CategoryMode.TransferOptional -> CategoryPickMode.TransferOptional
            else -> CategoryPickMode.Expense
        }
    override val categoryId get() = ready?.selectedCategoryId

    override fun selectCategory(id: CategoryId) = model.selectCategory(id)
    override fun save() = model.save()
    override fun onKey(key: KeypadKey) = model.onKey(key)
    override fun clearAmount() = model.clearAmount()
    override fun setDate(date: LocalDate) = model.setDate(date)

    @Composable
    override fun Content(link: ScrollLink, onStep: (EntryStep) -> Unit) {
        val state by model.state.collectAsState()
        (state as? EntryUiState.Ready)?.let { EntryForm(link, it, model, look, input, onStep) }
    }
}

internal class DebtSheetForm(val model: DebtEntryViewModel) : SheetForm {
    override val left get() = model.envelopesLeft
    override val bar = combine(model.state, model.edited, model.saving) { state, edited, saving ->
        (state as? DebtEntryUiState.Ready)?.let {
            val title = if (it.isEdit) "Изменить долг" else if (it.post != null) "Провести" else "Долг"
            IosEntryBar(title, it.dateChip, IosDay(it.date), it.lastDay?.let(::IosDay), it.isEdit, it.canSave, it.keypadVisible, edited, saving, doneLabel(it.post != null, it.futureNote != null))
        }
    }
    override val messages get() = model.messages
    override val closed get() = model.closed
    override val categoryMode get() = CategoryPickMode.TransferOptional
    override val categoryId get() = (model.state.value as? DebtEntryUiState.Ready)?.envelope?.selectedId

    override fun selectCategory(id: CategoryId) = model.selectCategory(id)
    override fun save() = model.save()
    override fun onKey(key: KeypadKey) = model.onKey(key)
    override fun clearAmount() = model.clearAmount()
    override fun setDate(date: LocalDate) = model.setDate(date)

    @Composable
    override fun Content(link: ScrollLink, onStep: (EntryStep) -> Unit) {
        val state by model.state.collectAsState()
        val envelopes by left.collectAsState(emptyMap())
        (state as? DebtEntryUiState.Ready)?.let { DebtForm(link, it, envelopes, model, onStep) }
    }
}

private fun doneLabel(posting: Boolean, future: Boolean) = if (!posting) "Записать" else if (future) "Сохранить" else "Провести"

private val EntryUiState.Ready.canSave: Boolean
    get() {
        val first = foreign?.original ?: from
        return fromAccounts.any { it.selected } && typedAmount(first.value, first.code).ready
    }

private val DebtEntryUiState.Ready.canSave: Boolean
    get() = accounts.any { it.selected } && (newPerson != null || people.any { it.selected }) && typedAmount(amount.value.removePrefix("+"), amount.code).ready
