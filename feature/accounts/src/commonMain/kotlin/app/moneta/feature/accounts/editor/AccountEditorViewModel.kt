package app.moneta.feature.accounts.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.countsInSavingsByDefault
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.rates.RatesCalendar
import app.moneta.feature.accounts.logic.AccountErrors
import app.moneta.feature.accounts.logic.AccountForm
import app.moneta.feature.accounts.logic.AccountFormResult
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import app.moneta.core.model.common.TodaySource
import kotlinx.coroutines.flow.combine

sealed interface AccountEditorUiState {
    data object Loading : AccountEditorUiState
    data class Ready(val initial: AccountForm, val today: LocalDate) : AccountEditorUiState
}

/** Creating an account: a blank form (card, main currency or AMD, in budget, today) and `create` on save. */
class AccountEditorViewModel(
    private val accounts: AccountRepository,
    settings: SettingsRepository,
    today: TodaySource,
) : ViewModel() {
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    private val closedChannel = Channel<AccountId>(Channel.BUFFERED)

    /** True while a save runs and after it succeeded: a repeated tap must not create a second account. */
    private var saving = false

    val state: StateFlow<AccountEditorUiState> = combine(settings.observeBudgetSettings(), today.observeToday()) { budget, day ->
        AccountEditorUiState.Ready(AccountForm.blank(budget.mainCurrency ?: RatesCalendar.AMD, day), day) as AccountEditorUiState
    }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), AccountEditorUiState.Loading)

    val messages: Flow<String> = messageChannel.receiveAsFlow()

    /** The account was created, its id: the screen should close. */
    val closed: Flow<AccountId> = closedChannel.receiveAsFlow()

    fun save(form: AccountForm) {
        if (saving) return
        when (val result = form.validate()) {
            is AccountFormResult.Invalid -> messageChannel.trySend(result.errors.first().text)
            is AccountFormResult.Valid -> {
                saving = true
                viewModelScope.launch {
                    try {
                        val id = accounts.create(result.input)
                        val (bank, paymentSystem) = form.rateSettings()
                        if (bank != null || paymentSystem != null) accounts.updateRateSettings(id, bank, paymentSystem)
                        val savings = form.savingsOn()
                        if (savings != form.type.countsInSavingsByDefault()) accounts.updateCountInSavings(id, savings)
                        if (result.goal != null || result.loanPlan != null) accounts.updatePlanning(id, result.goal, result.loanPlan)
                        closedChannel.send(id)
                    } catch (error: DomainException) {
                        saving = false
                        messageChannel.send(AccountErrors.forSave(error))
                    }
                }
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
