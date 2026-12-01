package app.moneytracker.feature.budget.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.core.budget.BudgetService
import app.moneytracker.core.budget.BudgetSnapshot
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.model.operation.OperationFilter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth
import kotlinx.datetime.plusMonth

/** Budget screen: free money and envelopes of one month, with explicit allocation actions only. */
@OptIn(ExperimentalCoroutinesApi::class)
class BudgetViewModel(
    private val service: BudgetService,
    categories: CategoryRepository,
    accounts: AccountRepository,
    operations: OperationRepository,
    payees: PayeeRepository,
    private val settings: SettingsRepository,
    initialMonth: YearMonth,
) : ViewModel() {
    private val month = MutableStateFlow(initialMonth)
    private val errorChannel = Channel<DomainException>(Channel.BUFFERED)

    val state: StateFlow<BudgetUiState> = month.flatMapLatest { selected ->
        combine(
            service.observeMonth(selected),
            categories.observeCategories(includeArchived = true),
            accounts.observeAccounts(includeArchived = true),
            operations.observeOperations(OperationFilter(from = selected.firstDay, to = selected.lastDay)),
            payees.observePayees(),
        ) { snapshot, categoryList, accountList, operationList, payeeList ->
            BudgetUiMapper.budget(snapshot, categoryList, accountList, operationList, payeeList)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), BudgetUiState.Loading)

    /** Spending of the month before the shown one by envelope, in whole units: «как в <месяце>» of the edit sheet. */
    val lastMonthSpent: StateFlow<Map<CategoryId, Money>> = month.flatMapLatest { selected ->
        service.observeMonth(selected.minusMonth()).map { previous ->
            val currency = (previous as? BudgetSnapshot.Ready)?.month?.mainCurrency
            if (currency == null) emptyMap() else AllocateUiMapper.lastMonthSpending(previous, currency)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyMap())

    /** Rejected actions, e.g. a month before the budget start. */
    val errors: Flow<DomainException> = errorChannel.receiveAsFlow()

    fun showMonth(target: YearMonth) {
        month.value = target
    }

    fun showNextMonth() {
        month.value = month.value.plusMonth()
    }

    fun showPreviousMonth() {
        month.value = month.value.minusMonth()
    }

    /** Starts the budget from [month] (P6 clean start); the main currency must already be chosen. */
    fun startBudget(month: YearMonth) {
        viewModelScope.launch { settings.setBudgetStartMonth(month) }
    }

    fun setAllocated(categoryId: CategoryId, amount: Money, onDone: () -> Unit = {}) =
        act(onDone) { service.setAllocated(categoryId, it, amount) }

    /** [onDone] runs only when the action was accepted. */
    private fun act(onDone: () -> Unit, action: suspend (YearMonth) -> Unit) {
        val selected = month.value
        viewModelScope.launch {
            try {
                action(selected)
                onDone()
            } catch (error: DomainException) {
                errorChannel.send(error)
            }
        }
    }
}

internal const val STOP_TIMEOUT_MILLIS = 5_000L
