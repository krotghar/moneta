package app.moneta.feature.categories.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.categories.logic.CategoryMessages
import app.moneta.feature.categories.logic.PayeeRowUi
import app.moneta.feature.categories.logic.PayeeSpending
import app.moneta.feature.categories.logic.PayeesList
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

enum class PayeeSort(val key: String) { Count("count"), Name("name"), Last("last") }

/** [rows] are filtered and sorted for the table, [all] is every payee by the number of operations. */
data class PayeeTableState(
    val isLoading: Boolean = true,
    val query: String = "",
    val sort: PayeeSort = PayeeSort.Count,
    val descending: Boolean = true,
    val rows: List<PayeeRowUi> = emptyList(),
    val all: List<PayeeRowUi> = emptyList(),
    val today: LocalDate? = null,
)

/** «Получатели» of a wide window: the table with what the phone list does not show. */
class PayeeTableViewModel(
    payees: PayeeRepository,
    operations: OperationRepository,
    recurring: RecurringOperationRepository,
    categories: CategoryRepository,
    spending: Flow<PayeeSpending?>,
    today: TodaySource,
    private val edits: DirectoryEdits,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val sort = MutableStateFlow(PayeeSort.Count to true)
    private var writing = false
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    private val all = combine(
        payees.observePayees(),
        operations.observeOperations(),
        recurring.observeRecurringOperations(),
        categories.observeCategories(includeArchived = true),
        spending,
        PayeesList::build,
    )

    val state: StateFlow<PayeeTableState> = combine(all, query, sort, today.observeToday()) { rows, text, (by, descending), day ->
        PayeeTableState(
            isLoading = false,
            query = text,
            sort = by,
            descending = descending,
            rows = sorted(PayeesList.filter(rows, text), by, descending),
            all = rows,
            today = day,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), PayeeTableState())

    fun setQuery(value: String) {
        query.value = value
    }

    fun setSort(by: PayeeSort, descending: Boolean) {
        sort.value = by to descending
    }

    /** [done] runs after the merge; a second call while the first one is written is ignored. */
    fun merge(from: List<PayeeId>, into: PayeeId, done: () -> Unit = {}) = write(CategoryMessages::mergePayee, done) {
        edits.mergePayees(from - into, into)
    }

    fun delete(id: PayeeId, done: () -> Unit = {}) = write(CategoryMessages::deletePayee, done) { edits.deletePayee(id) }

    private fun write(message: (DomainException) -> String, done: () -> Unit, block: suspend () -> Unit) {
        if (writing) return
        writing = true
        viewModelScope.launch {
            try {
                // The write and its undo are one, whatever becomes of the screen.
                withContext(NonCancellable) { block() }
                done()
            } catch (error: DomainException) {
                messageChannel.send(message(error))
            } finally {
                writing = false
            }
        }
    }

    private fun sorted(rows: List<PayeeRowUi>, by: PayeeSort, descending: Boolean): List<PayeeRowUi> {
        val ascending: Comparator<PayeeRowUi> = when (by) {
            PayeeSort.Count -> compareBy { it.operationCount }
            PayeeSort.Name -> compareBy { it.name.lowercase() }
            PayeeSort.Last -> compareBy { it.lastDate }
        }
        val order = if (descending) ascending.reversed() else ascending
        return rows.sortedWith(order.thenBy { it.name.lowercase() })
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
