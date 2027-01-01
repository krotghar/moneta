package app.moneta.feature.budget.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.budget.BudgetService
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.Money
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.tag.Tag
import kotlinx.datetime.LocalDate
import app.moneta.core.model.operation.OperationFilter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth
import kotlinx.datetime.plusMonth
import kotlinx.datetime.yearMonth

/** What the rows of operations are made with beside the operations themselves. */
private data class Extras(val payees: List<Payee>, val rules: List<RecurringOperation>, val tags: List<Tag>, val today: LocalDate)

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
    today: TodaySource,
    tags: TagRepository,
    initialMonth: YearMonth,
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
            combine(
                payees.observePayees(), recurring.observeRecurringOperations(), tags.observeTags(includeArchived = true),
                today.observeToday(), ::Extras,
            ),
        ) { snapshot, categoryList, accountList, operationList, extras ->
            BudgetUiMapper.budget(
                snapshot, categoryList, accountList, operationList, extras.payees, extras.rules, extras.tags, extras.today,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), BudgetUiState.Loading)

    /**
     * The months the switch offers: from the first operation, the budget start or the current month, whichever is the
     * earliest, to the month after the current one. `null` until known.
     */
    val months: StateFlow<ClosedRange<YearMonth>?> = combine(
        // Followed: the model of the phone lives as long as the app, and an older operation may come meanwhile.
        operations.observeOperations().map { all -> all.minOfOrNull { it.date }?.yearMonth }.distinctUntilChanged(),
        settings.observeBudgetSettings(),
        today.observeToday(),
    ) { first, budget, date ->
        val current = date.yearMonth
        listOfNotNull(first, budget.startMonth, current).min()..current.plusMonth()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    /** Rejected actions, e.g. a month before the budget start. */
    val errors: Flow<DomainException> = errorChannel.receiveAsFlow()

    fun showMonth(target: YearMonth) {
        month.value = target
    }

    /** Not past the last of [months], while they are known. */
    fun showNextMonth() {
        val last = months.value?.endInclusive
        if (last == null || month.value < last) month.value = month.value.plusMonth()
    }

    /** Not before the first of [months], while they are known. */
    fun showPreviousMonth() {
        val first = months.value?.start
        if (first == null || month.value > first) month.value = month.value.minusMonth()
    }

    /** Starts the budget from [month] (P6 clean start); the main currency must already be chosen. */
    fun startBudget(month: YearMonth) {
        viewModelScope.launch { settings.setBudgetStartMonth(month) }
    }

    /** [month] — the one shown where the amount was typed: the one asked for may not be on the screen yet. */
    fun setAllocated(categoryId: CategoryId, month: YearMonth, amount: Money, onDone: () -> Unit = {}) =
        act(onDone) { service.setAllocated(categoryId, month, amount) }

    /** Moves [amount] between envelopes of the shown [month]; `null` is «Свободные». */
    fun move(from: CategoryId?, to: CategoryId?, month: YearMonth, amount: Money, onDone: () -> Unit = {}) =
        act(onDone) { service.move(from, to, month, amount) }

    /** Returns the money of an archived envelope to «Свободные»; [onDone] runs only when it went through. */
    fun releaseToFree(categoryId: CategoryId, onDone: () -> Unit = {}) =
        act(onDone) { service.releaseToFree(categoryId) }

    /** [onDone] runs only when the action was accepted. */
    private fun act(onDone: () -> Unit, action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
                onDone()
            } catch (error: DomainException) {
                errorChannel.send(error)
            }
        }
    }
}

internal const val STOP_TIMEOUT_MILLIS = 5_000L
