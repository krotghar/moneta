package app.moneta.feature.accounts.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.feature.accounts.logic.AccountTurnover
import app.moneta.feature.accounts.logic.Turnover
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate

/** What the table needs besides the summary: the money of this month up to [today] and the accounts themselves. */
internal data class AccountsMonth(
    val today: LocalDate,
    val turnover: Map<AccountId, Turnover>,
    val accounts: Map<AccountId, Account>,
)

@OptIn(ExperimentalCoroutinesApi::class)
internal class AccountsTableViewModel(
    accounts: AccountRepository,
    operations: OperationRepository,
    today: TodaySource,
) : ViewModel() {
    /** `null` while loading. */
    val state: StateFlow<AccountsMonth?> = today.observeToday().flatMapLatest { day ->
        val month = OperationFilter(from = LocalDate(day.year, day.month, 1), to = day)
        combine(accounts.observeAccounts(includeArchived = true), operations.observeOperations(month)) { list, monthOperations ->
            AccountsMonth(day, AccountTurnover.of(monthOperations, list.map { it.id }.toSet()), list.associateBy { it.id })
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
