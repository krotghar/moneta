package app.moneta.feature.operations.recurring

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.operations.recurring.logic.RecurringListMapper
import app.moneta.feature.operations.recurring.logic.RecurringListUi
import app.moneta.feature.operations.recurring.logic.RecurringRefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

private const val STOP_TIMEOUT_MILLIS = 5_000L

internal sealed interface RecurringListState {
    data object Loading : RecurringListState
    data class Ready(val list: RecurringListUi) : RecurringListState
}

/** The list of recurring rules: active ones by the next awaited date, finished ones below. */
internal class RecurringListViewModel(
    recurring: RecurringOperationRepository,
    accounts: AccountRepository,
    categories: CategoryRepository,
    payees: PayeeRepository,
    today: TodaySource,
) : ViewModel() {

    private val refs = combine(
        accounts.observeAccounts(includeArchived = true),
        categories.observeCategories(includeArchived = true),
        payees.observePayees(),
        ::RecurringRefs,
    )

    private val withUpcoming = MutableStateFlow(false)

    /** Asked by the section of a wide window. */
    fun wantUpcoming() {
        withUpcoming.value = true
    }

    val state: StateFlow<RecurringListState> = combine(
        recurring.observeRecurringOperations(),
        recurring.observeHandled(),
        refs,
        combine(today.observeToday(), withUpcoming, ::Pair),
    ) { rules, handled, references, (day, upcoming) ->
        RecurringListState.Ready(RecurringListMapper.map(rules, handled, references, day, upcoming)) as RecurringListState
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), RecurringListState.Loading)
}
