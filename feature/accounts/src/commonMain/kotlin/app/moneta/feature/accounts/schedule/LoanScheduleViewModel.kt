package app.moneta.feature.accounts.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.repository.AccountRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

sealed interface LoanScheduleUiState {
    data object Loading : LoanScheduleUiState
    data object NotFound : LoanScheduleUiState
    data class Content(val schedule: LoanScheduleUi) : LoanScheduleUiState
}

/** The full reference schedule of a loan: every row with interest and principal. */
class LoanScheduleViewModel(accountId: AccountId, accounts: AccountRepository, today: TodaySource) : ViewModel() {
    val state: StateFlow<LoanScheduleUiState> = combine(accounts.observeAccount(accountId), today.observeToday()) { account, day ->
        if (account == null) LoanScheduleUiState.NotFound else LoanScheduleUiState.Content(LoanScheduleMapper.map(account, day))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), LoanScheduleUiState.Loading)

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
