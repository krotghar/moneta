package app.moneytracker.feature.accounts.card

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationFilter
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.rates.RatesCalendar
import app.moneytracker.feature.accounts.logic.AccountErrors
import app.moneytracker.feature.accounts.logic.AccountForm
import app.moneytracker.feature.accounts.logic.AccountFormResult
import app.moneytracker.feature.accounts.logic.cardSubtitle
import app.moneytracker.feature.accounts.logic.t13Note
import app.moneytracker.feature.accounts.logic.toInput
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Clock

sealed interface AccountCardUiState {
    data object Loading : AccountCardUiState
    data object NotFound : AccountCardUiState

    /**
     * [confirmBudgetChange] is the flag value waiting for the user's confirmation (P7), `null` when there is no
     * dialog. [form] is the account as a form, shown when [editing].
     */
    data class Content(
        val account: Account,
        val balance: Money,
        val subtitle: String,
        val hasOperations: Boolean,
        val operations: List<AccountOperationRow>,
        val canShowAll: Boolean,
        val t13Note: String?,
        val confirmBudgetChange: Boolean?,
        val editing: Boolean,
        val form: AccountForm,
    ) : AccountCardUiState
}

private data class CardLocal(val showAll: Boolean = false, val confirm: Boolean? = null, val editing: Boolean = false)

private data class CardData(
    val account: Account?,
    val accounts: List<Account>,
    val balances: Map<AccountId, Money>,
    val operations: List<Operation>,
    val categories: List<Category>,
)

/** Account card: balance, the «Учитывать в бюджете» flag with the P7 confirmation, recent operations, editing. */
class AccountCardViewModel(
    private val accountId: AccountId,
    private val accounts: AccountRepository,
    private val operations: OperationRepository,
    categories: CategoryRepository,
    settings: SettingsRepository,
    private val clock: Clock,
) : ViewModel() {
    private val operationFilter = OperationFilter(accountId = accountId)
    private val local = MutableStateFlow(CardLocal())
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    private val closedChannel = Channel<Unit>(Channel.BUFFERED)
    private var busy = false

    private val data: Flow<CardData> = combine(
        accounts.observeAccount(accountId),
        accounts.observeAccounts(includeArchived = true),
        accounts.observeBalances(),
        operations.observeOperations(operationFilter),
        categories.observeCategories(includeArchived = true),
    ) { account, accountList, balanceList, operationList, categoryList ->
        CardData(account, accountList, balanceList.associate { it.accountId to it.balance }, operationList, categoryList)
    }

    val state: StateFlow<AccountCardUiState> = combine(data, settings.observeBudgetSettings(), local) { card, budget, ui ->
        val account = card.account ?: return@combine AccountCardUiState.NotFound
        val shown = if (ui.showAll) card.operations else card.operations.take(RECENT_COUNT)
        AccountCardUiState.Content(
            account = account,
            balance = card.balances[account.id] ?: account.startBalance,
            subtitle = cardSubtitle(account),
            hasOperations = card.operations.isNotEmpty(),
            operations = AccountOperationsMapper.map(
                operations = shown,
                accountId = accountId,
                accountsById = card.accounts.associateBy { it.id },
                categoriesById = card.categories.associateBy { it.id },
                today = RatesCalendar.today(clock),
            ),
            canShowAll = !ui.showAll && card.operations.size > RECENT_COUNT,
            t13Note = t13Note(account, budget.mainCurrency ?: RatesCalendar.AMD),
            confirmBudgetChange = ui.confirm,
            editing = ui.editing,
            form = AccountForm.of(account),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), AccountCardUiState.Loading)

    /** Texts for a snackbar: rejected actions. */
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    /** The account was deleted: the screen should close. */
    val closed: Flow<Unit> = closedChannel.receiveAsFlow()

    fun showAll() = local.update { it.copy(showAll = true) }

    /** The switch: an account with operations asks for confirmation first, because past months are recounted. */
    fun requestBudgetFlag(on: Boolean) {
        viewModelScope.launch {
            val account = accounts.observeAccount(accountId).first() ?: return@launch
            if (account.inBudget == on) return@launch
            val hasOperations = operations.observeOperations(operationFilter).first().isNotEmpty()
            if (hasOperations) {
                local.update { it.copy(confirm = on) }
            } else {
                write { accounts.update(accountId, account.toInput(inBudget = on)) }
            }
        }
    }

    fun confirmBudgetChange() {
        val on = local.value.confirm ?: return
        local.update { it.copy(confirm = null) }
        viewModelScope.launch {
            val account = accounts.observeAccount(accountId).first() ?: return@launch
            write { accounts.update(accountId, account.toInput(inBudget = on)) }
        }
    }

    fun dismissBudgetChange() = local.update { it.copy(confirm = null) }

    fun startEdit() = local.update { it.copy(editing = true) }

    fun cancelEdit() = local.update { it.copy(editing = false) }

    /** Saves the edited fields; the budget flag and archive state are not taken from the form (P7 goes through the switch). */
    fun save(form: AccountForm) {
        if (busy) return
        when (val result = form.validate()) {
            is AccountFormResult.Invalid -> messageChannel.trySend(result.errors.first().text)
            is AccountFormResult.Valid -> exclusively {
                val account = accounts.observeAccount(accountId).first() ?: return@exclusively
                val input = result.input.copy(inBudget = account.inBudget, archived = account.archived)
                if (write { accounts.update(accountId, input) } == null) local.update { it.copy(editing = false) }
            }
        }
    }

    fun archive() = setArchived(true)

    fun unarchive() = setArchived(false)

    fun delete() {
        viewModelScope.launch {
            try {
                accounts.delete(accountId)
                closedChannel.send(Unit)
            } catch (error: DomainException) {
                messageChannel.send(AccountErrors.forDelete(error))
            }
        }
    }

    private fun setArchived(archived: Boolean) {
        exclusively {
            val account = accounts.observeAccount(accountId).first() ?: return@exclusively
            write { accounts.update(accountId, account.toInput(archived = archived)) }
        }
    }

    /** Runs [action] unless another save or archive is in progress; a second call meanwhile is ignored. */
    private fun exclusively(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                action()
            } finally {
                busy = false
            }
        }
    }

    /** Runs a repository write; a rejection becomes a message and is returned. */
    private suspend fun write(action: suspend () -> Unit): DomainException? =
        try {
            action()
            null
        } catch (error: DomainException) {
            messageChannel.send(AccountErrors.forSave(error))
            error
        }

    private companion object {
        const val RECENT_COUNT = 5
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
