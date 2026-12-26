package app.moneta.feature.accounts.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.countsInSavingsByDefault
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.rates.RatesCalendar
import app.moneta.feature.accounts.logic.AccountErrors
import app.moneta.feature.accounts.logic.AccountForm
import app.moneta.feature.accounts.logic.AccountFormResult
import app.moneta.feature.accounts.logic.accountState
import app.moneta.feature.accounts.logic.undoAccountCreate
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    private val goals: SavingsGoalRepository,
    today: TodaySource,
    private val undo: UndoHistory = UndoHistory(),
) : ViewModel() {
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    private val resultChannel = Channel<SaveResult>(Channel.BUFFERED)

    /** True while a save runs and after it succeeded: a repeated tap must not create a second account. */
    private var saving = false

    /** True while the writes of a save run. */
    var writing = false
        private set

    /** The account of a failed save that could not be taken back: the next save completes it instead of creating. */
    private var createdId: AccountId? = null

    val state: StateFlow<AccountEditorUiState> = combine(settings.observeBudgetSettings(), today.observeToday()) { budget, day ->
        AccountEditorUiState.Ready(AccountForm.blank(budget.mainCurrency ?: RatesCalendar.AMD, day), day) as AccountEditorUiState
    }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), AccountEditorUiState.Loading)

    val messages: Flow<String> = messageChannel.receiveAsFlow()

    /** One answer per [save]; [SaveResult.Saved] carries the id of the created account. */
    internal val saveResults: Flow<SaveResult> = resultChannel.receiveAsFlow()

    internal val draft = AccountDraft()

    fun save(form: AccountForm) = save(form, undoable = false)

    /** «Сохранить» of the card of a wide window: the new account can be taken back from the history. */
    fun saveInCard(form: AccountForm) = save(form, undoable = true)

    private fun save(form: AccountForm, undoable: Boolean) {
        if (saving) {
            resultChannel.trySend(SaveResult.Failed())
            return
        }
        draft.refused = null
        draft.refusal(form, wide = undoable)?.let {
            messageChannel.trySend(it.text)
            refuse(it.field)
            return
        }
        when (val result = form.validate()) {
            is AccountFormResult.Invalid -> {
                messageChannel.trySend(result.errors.first().text)
                refuse(result.errors.first().field)
            }
            is AccountFormResult.Valid -> {
                saving = true
                writing = true
                viewModelScope.launch {
                    // Leaving in the middle of the writes must not leave half of an account.
                    withContext(NonCancellable) {
                        try {
                            val id = write(form, result)
                            if (undoable) {
                                val written = accountState(result.input, form.rateSettings(), form.savingsOn(), result.goal, result.loanPlan)
                                undo.record("Счёт добавлен: ${result.input.name}") { undoAccountCreate(accounts, goals, id, written) }
                            }
                            writing = false
                            draft.clear()
                            resultChannel.send(SaveResult.Saved(id))
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Throwable) {
                            saving = false
                            writing = false
                            messageChannel.send(
                                when {
                                    createdId != null -> AccountErrors.SAVED_IN_PART
                                    error is DomainException -> AccountErrors.forSave(error)
                                    else -> AccountErrors.SAVE_FAILED
                                },
                            )
                            resultChannel.send(SaveResult.Failed())
                        }
                    }
                }
            }
        }
    }

    private fun refuse(field: String?) {
        draft.refused = field
        resultChannel.trySend(SaveResult.Failed(field))
    }

    private suspend fun write(form: AccountForm, valid: AccountFormResult.Valid): AccountId {
        val (bank, paymentSystem) = form.rateSettings()
        val savings = form.savingsOn()
        createdId?.let { id ->
            try {
                accounts.update(id, valid.input)
                // Everything, the defaults too: the type may have changed since the account was created.
                accounts.updateRateSettings(id, bank, paymentSystem)
                accounts.updateCountInSavings(id, savings)
                accounts.updatePlanning(id, valid.goal, valid.loanPlan)
                return id
            } catch (error: DomainException.NotFound) {
                createdId = null
            }
        }
        val id = accounts.create(valid.input)
        try {
            if (bank != null || paymentSystem != null) accounts.updateRateSettings(id, bank, paymentSystem)
            if (savings != form.type.countsInSavingsByDefault()) accounts.updateCountInSavings(id, savings)
            if (valid.goal != null || valid.loanPlan != null) accounts.updatePlanning(id, valid.goal, valid.loanPlan)
        } catch (error: Throwable) {
            try {
                accounts.delete(id)
            } catch (_: Throwable) {
                createdId = id
            }
            throw error
        }
        return id
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
