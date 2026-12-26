package app.moneta.feature.categories.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.categories.logic.CategoryMessages
import app.moneta.feature.categories.logic.PayeeRowUi
import app.moneta.feature.categories.logic.PayeeSpending
import app.moneta.feature.categories.logic.PayeesList
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [all] is every payee for «Объединить с…», [rows] — the list under the search. */
data class PayeesState(
    val isLoading: Boolean = true,
    val query: String = "",
    val rows: List<PayeeRowUi> = emptyList(),
    val all: List<PayeeRowUi> = emptyList(),
)

/** «Получатели» in «Ещё»: by frequency with a search; rename, merge a duplicate into another, delete an unused one. */
class PayeesViewModel(
    private val payees: PayeeRepository,
    operations: OperationRepository,
    recurring: RecurringOperationRepository,
    categories: CategoryRepository,
    spending: Flow<PayeeSpending?> = flowOf(null),
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val messageChannel = Channel<String>(Channel.BUFFERED)

    // Counting goes over every operation: it runs when they change, not on every letter of the search.
    private val all = combine(
        payees.observePayees(),
        operations.observeOperations(),
        recurring.observeRecurringOperations(),
        categories.observeCategories(includeArchived = true),
        spending,
        PayeesList::build,
    )

    val state: StateFlow<PayeesState> = combine(all, query) { rows, text ->
        PayeesState(isLoading = false, query = text, rows = PayeesList.filter(rows, text), all = rows)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), PayeesState())

    val messages: Flow<String> = messageChannel.receiveAsFlow()

    fun setQuery(value: String) {
        query.value = value
    }

    fun rename(id: PayeeId, name: String) = action(CategoryMessages::renamePayee) { payees.rename(id, name.trim()) }

    fun merge(from: PayeeId, into: PayeeId) = action(CategoryMessages::mergePayee) { payees.merge(from, into) }

    fun delete(id: PayeeId) = action(CategoryMessages::deletePayee) { payees.delete(id) }

    private fun action(message: (DomainException) -> String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (error: DomainException) {
                messageChannel.send(message(error))
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
