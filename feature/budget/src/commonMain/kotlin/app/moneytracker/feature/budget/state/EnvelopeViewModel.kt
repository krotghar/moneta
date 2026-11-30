package app.moneytracker.feature.budget.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.core.budget.BudgetService
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.operation.OperationFilter
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.YearMonth

/** Envelope screen: every figure of one envelope in one month with its breakdown lines. */
class EnvelopeViewModel(
    private val service: BudgetService,
    categories: CategoryRepository,
    accounts: AccountRepository,
    operations: OperationRepository,
    payees: PayeeRepository,
    private val categoryId: CategoryId,
    private val month: YearMonth,
) : ViewModel() {
    private val errorChannel = Channel<DomainException>(Channel.BUFFERED)

    val state: StateFlow<EnvelopeUiState> = combine(
        service.observeMonth(month),
        categories.observeCategories(includeArchived = true),
        accounts.observeAccounts(includeArchived = true),
        operations.observeOperations(OperationFilter(from = month.firstDay, to = month.lastDay)),
        payees.observePayees(),
    ) { snapshot, categoryList, accountList, operationList, payeeList ->
        BudgetUiMapper.envelope(snapshot, categoryId, categoryList, accountList, operationList, payeeList)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), EnvelopeUiState.Loading)

    val errors: Flow<DomainException> = errorChannel.receiveAsFlow()

    fun assign(amount: Money) = act { service.assign(categoryId, month, amount) }

    fun returnToFree(amount: Money) = act { service.returnToFree(categoryId, month, amount) }

    fun moveTo(target: CategoryId, amount: Money) = act { service.move(categoryId, target, month, amount) }

    fun setAllocated(amount: Money) = act { service.setAllocated(categoryId, month, amount) }

    private fun act(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (error: DomainException) {
                errorChannel.send(error)
            }
        }
    }
}
