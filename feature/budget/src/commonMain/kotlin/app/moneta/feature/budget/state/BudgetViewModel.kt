package app.moneta.feature.budget.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.BudgetTreeNotice
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.Money
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.operation.OperationFilter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    recurring: RecurringOperationRepository,
    initialMonth: YearMonth,
    private val treeNotice: BudgetTreeNotice = BudgetTreeNotice.None,
) : ViewModel() {
    private val month = MutableStateFlow(initialMonth)
    private val errorChannel = Channel<DomainException>(Channel.BUFFERED)

    /** The month asked for; [state] shows it a moment later. */
    val selectedMonth: StateFlow<YearMonth> = month.asStateFlow()

    val state: StateFlow<BudgetUiState> = month.flatMapLatest { selected ->
        combine(
            service.observeMonth(selected),
            categories.observeCategories(includeArchived = true),
            accounts.observeAccounts(includeArchived = true),
            operations.observeOperations(OperationFilter(from = selected.firstDay, to = selected.lastDay)),
            combine(payees.observePayees(), recurring.observeRecurringOperations(), ::Pair),
        ) { snapshot, categoryList, accountList, operationList, (payeeList, ruleList) ->
            BudgetUiMapper.budget(snapshot, categoryList, accountList, operationList, payeeList, ruleList)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), BudgetUiState.Loading)

    /** The one-time notice about the recalculated history: the budget has started and has a group with subcategories (6.9). */
    val treeNoticeShown: StateFlow<Boolean> = combine(treeNotice.observeSeen(), state) { seen, current ->
        !seen && current is BudgetUiState.Ready && !current.isBeforeStart && current.groups.any { it.hasSubcategories }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), false)

    fun dismissTreeNotice() {
        viewModelScope.launch { treeNotice.markSeen() }
    }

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

    /** Moves [amount] between envelopes of the shown month; `null` is «Свободные». */
    fun move(from: CategoryId?, to: CategoryId?, amount: Money, onDone: () -> Unit = {}) =
        act(onDone) { service.move(from, to, it, amount) }

    /** Returns the money of an archived envelope to «Свободные»; [onDone] runs only when it went through. */
    fun releaseToFree(categoryId: CategoryId, onDone: () -> Unit = {}) =
        act(onDone) { service.releaseToFree(categoryId) }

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
