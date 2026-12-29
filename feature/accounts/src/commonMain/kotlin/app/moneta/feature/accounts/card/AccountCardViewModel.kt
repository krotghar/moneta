package app.moneta.feature.accounts.card

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.Category
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.accountIds
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.PlannedView
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.rates.Conversion
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RatesCalendar
import app.moneta.feature.accounts.editor.AccountDraft
import app.moneta.feature.accounts.editor.AccountField
import app.moneta.feature.accounts.editor.SaveResult
import app.moneta.feature.accounts.editor.field
import app.moneta.feature.accounts.editor.onto
import app.moneta.feature.accounts.logic.AccountErrors
import app.moneta.feature.accounts.logic.AccountForm
import app.moneta.feature.accounts.logic.AccountFormResult
import app.moneta.feature.accounts.logic.AccountState
import app.moneta.feature.accounts.logic.accountState
import app.moneta.feature.accounts.logic.state
import app.moneta.feature.accounts.logic.undoAccountEdit
import app.moneta.feature.accounts.logic.cardSubtitle
import app.moneta.feature.accounts.logic.t13Note
import app.moneta.feature.accounts.logic.toInput
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.time.Clock

sealed interface AccountCardUiState {
    data object Loading : AccountCardUiState
    data object NotFound : AccountCardUiState

    /**
     * [confirmBudgetChange] is the flag value waiting for the user's confirmation (P7), `null` when there is no
     * dialog. [form] is the account as a form, shown when [editing]. [convertedBalance] is the balance in the main
     * currency at today's rate, `null` when the account is in the main currency or there is no rate. [operations] are
     * dated up to today, [planned] are later ones.
     */
    data class Content(
        val account: Account,
        val balance: Money,
        val convertedBalance: Money?,
        val subtitle: String,
        val hasOperations: Boolean,
        val operations: List<AccountHistoryDay>,
        val planned: AccountPlannedBlock?,
        val hasMore: Boolean,
        val t13Note: String?,
        val confirmBudgetChange: Boolean?,
        val editing: Boolean,
        val form: AccountForm,
        val plan: CardPlan? = null,
        val today: LocalDate,
    ) : AccountCardUiState
}

private data class CardLocal(
    val limit: Int = HISTORY_PAGE_SIZE,
    /** The edited form whose budget flag waits for the P7 confirmation. */
    val confirm: AccountForm? = null,
    val editing: Boolean = false,
    val depositExpanded: Boolean = false,
)

private data class CardBase(
    val day: LocalDate,
    val account: Account?,
    val accounts: List<Account>,
    val balances: Map<AccountId, Money>,
    val operations: List<Operation>,
    val categories: List<Category>,
)

private data class CardData(val base: CardBase, val view: PlannedView, val payees: List<Payee>, val rules: List<RecurringOperation>)

/** Account card: balance, operations history, editing (the «Учитывать в бюджете» flag with the P7 confirmation is in the form). */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountCardViewModel(
    private val accountId: AccountId,
    private val accounts: AccountRepository,
    private val operations: OperationRepository,
    categories: CategoryRepository,
    settings: SettingsRepository,
    private val exchangeRates: ExchangeRateRepository,
    private val rateConverter: RateConverter,
    private val clock: Clock,
    today: TodaySource,
    planner: RecurringPlanner,
    private val recurring: RecurringOperationRepository,
    payees: PayeeRepository,
    private val undo: UndoHistory = UndoHistory(),
) : ViewModel() {
    private val operationFilter = OperationFilter(accountId = accountId)
    private val local = MutableStateFlow(CardLocal())
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    private val closedChannel = Channel<Unit>(Channel.BUFFERED)
    private val skippedChannel = Channel<OccurrenceKey>(Channel.BUFFERED)
    private var busy = false
    private val skipping = mutableSetOf<OccurrenceKey>()

    /** True while a save, hiding or showing runs. */
    val writing: Boolean get() = busy

    /** The edit form as typed; dropped on «Отмена» and after a write. */
    internal val draft = AccountDraft()
    private val resultChannel = Channel<SaveResult>(Channel.BUFFERED)

    /** One answer per [save]; a save that waits for the budget dialog is answered by the dialog. */
    internal val saveResults: Flow<SaveResult> = resultChannel.receiveAsFlow()

    private val base: Flow<CardBase> = combine(
        accounts.observeAccount(accountId),
        accounts.observeAccounts(includeArchived = true),
        today.observeToday().flatMapLatest { day -> accounts.observeBalances(asOf = day).map { day to it } },
        operations.observeOperations(operationFilter),
        categories.observeCategories(includeArchived = true),
    ) { account, accountList, (day, balanceList), operationList, categoryList ->
        CardBase(day, account, accountList, balanceList.associate { it.accountId to it.balance }, operationList, categoryList)
    }

    private val data: Flow<CardData> = combine(base, planner.observeFeed(), payees.observePayees(), recurring.observeRecurringOperations(), ::CardData)

    private val budgetSettings = settings.observeBudgetSettings()

    /**
     * The balance in the main currency at today's rate. It depends only on the balance, the main currency and the
     * rates, so switching editing, dialogs or loading more history does not reload rates.
     */
    private val convertedBalance: Flow<Money?> = combine(
        data.map { (card) -> card.account?.let { card.balances[it.id] ?: it.startBalance } },
        budgetSettings.map { it.mainCurrency ?: RatesCalendar.AMD },
    ) { balance, main -> balance to main }
        .distinctUntilChanged()
        .combine(rateWrites()) { balanceAndMain, _ -> balanceAndMain }
        .mapLatest { (balance, main) -> balance?.let { convertedBalance(it, main) } }

    val state: StateFlow<AccountCardUiState> = combine(data, budgetSettings, local, convertedBalance) { (card, view, payeeList, ruleList), budget, ui, converted ->
        val account = card.account ?: return@combine AccountCardUiState.NotFound
        val main = budget.mainCurrency ?: RatesCalendar.AMD
        val today = card.day
        val balance = card.balances[account.id] ?: account.startBalance
        val (planned, past) = card.operations.partition { it.date > today }
        val shown = firstDays(past, ui.limit)
        val accountsById = card.accounts.associateBy { it.id }
        val categoriesById = card.categories.associateBy { it.id }
        val payeesById = payeeList.associateBy { it.id }
        AccountCardUiState.Content(
            account = account,
            balance = balance,
            convertedBalance = converted,
            subtitle = cardSubtitle(account, today),
            hasOperations = card.operations.isNotEmpty(),
            operations = AccountOperationsMapper.map(
                operations = shown,
                accountId = accountId,
                accountsById = accountsById,
                categoriesById = categoriesById,
                today = today,
                payeesById = payeesById,
            ),
            planned = AccountOperationsMapper.planned(
                operations = planned,
                occurrences = view.expected.filter { accountId in it.rule.details.accountIds() },
                account = account,
                accountsById = accountsById,
                categoriesById = categoriesById,
                payeesById = payeesById,
                today = today,
            ),
            hasMore = shown.size < past.size,
            t13Note = t13Note(account, main),
            confirmBudgetChange = ui.confirm?.budgetOn(),
            editing = ui.editing,
            form = AccountForm.of(account),
            today = today,
            plan = CardPlanMapper.map(
                account = account,
                balanceMinor = balance.amountMinor,
                today = today,
                depositExpanded = ui.depositExpanded,
                rule = if (account.type == AccountType.LOAN) {
                    CardPlanMapper.loanRule(account.id, account.name, account.currency, ruleList, card.accounts.associate { it.id to it.name }, today)
                } else {
                    null
                },
            ),
        ) as AccountCardUiState
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), AccountCardUiState.Loading)

    private suspend fun convertedBalance(balance: Money, main: CurrencyCode): Money? {
        if (balance.currency == main) return null
        return (rateConverter.convert(balance, main, RatesCalendar.today(clock)) as? Conversion.Converted)?.result
    }

    /** Fires on every write to the rates table, so the converted balance is recounted when a rate arrives. */
    private fun rateWrites(): Flow<Unit> =
        exchangeRates.observeRateOnOrBefore(WATCHED_CURRENCY, RatesCalendar.AMD, EARLIEST).map { }

    /** Texts for a snackbar: rejected actions. */
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    /** Occurrences skipped from the card: the screen shows «Пропущено» with «Вернуть». */
    val skipped: Flow<OccurrenceKey> = skippedChannel.receiveAsFlow()

    /** «Пропустить» on an awaited occurrence. */
    fun skip(key: OccurrenceKey) {
        viewModelScope.launch {
            try {
                recurring.skip(key.recurringOperationId, key.date)
                skippedChannel.send(key)
            } catch (_: DomainException.Conflict) {
                messageChannel.send("Уже проведена")
            } catch (_: DomainException) {
                messageChannel.send("Не удалось пропустить")
            }
        }
    }

    /** «Пропустить» in the card of a wide window: the skip can be taken back from the history. */
    fun skipInCard(key: OccurrenceKey) {
        if (!skipping.add(key)) return
        viewModelScope.launch {
            try {
                withContext(NonCancellable) {
                    recurring.skip(key.recurringOperationId, key.date)
                    undo.record("Пропущено") { recurring.unskip(key.recurringOperationId, key.date) }
                }
            } catch (_: DomainException.Conflict) {
                messageChannel.send("Уже проведена")
            } catch (_: DomainException) {
                messageChannel.send("Не удалось пропустить")
            } finally {
                skipping -= key
            }
        }
    }

    /** «Вернуть» after a skip. */
    fun unskip(key: OccurrenceKey) {
        viewModelScope.launch {
            try {
                recurring.unskip(key.recurringOperationId, key.date)
            } catch (_: DomainException) {
                messageChannel.send("Не удалось вернуть")
            }
        }
    }

    /** The account was deleted: the screen should close. */
    val closed: Flow<Unit> = closedChannel.receiveAsFlow()

    /** Shows the next page of the history. */
    fun loadMore() = local.update { it.copy(limit = it.limit + HISTORY_PAGE_SIZE) }

    /** «Изменить» in the P7 dialog: saves the waiting form with its budget flag. */
    fun confirmBudgetChange() {
        val form = local.value.confirm ?: return
        local.update { it.copy(confirm = null) }
        save(form, confirmed = true)
    }

    fun dismissBudgetChange() {
        if (local.value.confirm == null) return
        local.update { it.copy(confirm = null) }
        answer(SaveResult.Failed())
    }

    /** The collapsed interest line of a deposit / «Свернуть» under its table. */
    fun toggleSchedule() = local.update { it.copy(depositExpanded = !it.depositExpanded) }

    fun startEdit() = local.update { it.copy(editing = true) }

    /** Closes the form and drops the draft: «Отмена», and the screen's answer to a saved form. */
    fun cancelEdit() {
        draft.clear()
        local.update { it.copy(editing = false) }
    }

    /**
     * Saves the edited fields; the archive state is not taken from the form. A changed budget flag of an account with
     * operations asks for the P7 confirmation first: past months are recounted.
     */
    fun save(form: AccountForm) = save(form, confirmed = false)

    /**
     * «Сохранить» of the card of a wide window: the form says under the switch that past months are recounted, so there is
     * no dialog, and the edit can be taken back from the history.
     */
    fun saveInCard(form: AccountForm) = save(form, confirmed = true, undoable = true)

    private fun save(form: AccountForm, confirmed: Boolean, undoable: Boolean = false) {
        if (busy) {
            answer(SaveResult.Failed())
            return
        }
        draft.refused = null
        draft.refusal(form, wide = undoable)?.let {
            messageChannel.trySend(it.text)
            draft.refused = it.field
            answer(SaveResult.Failed(it.field))
            return
        }
        exclusively {
            try {
                val account = accounts.observeAccount(accountId).first()
                if (account == null) {
                    answer(SaveResult.Failed())
                    return@exclusively
                }
                // Only what was typed is written: the family may have changed the rest while the form was open.
                val merged = form.onto(AccountForm.of(account))
                val result = when (val checked = merged.validate()) {
                    is AccountFormResult.Invalid -> {
                        messageChannel.send(checked.errors.first().text)
                        draft.refused = checked.errors.first().field
                        answer(SaveResult.Failed(checked.errors.first().field))
                        return@exclusively
                    }
                    is AccountFormResult.Valid -> checked
                }
                val flagChanged = result.input.inBudget != account.inBudget
                if (flagChanged && !confirmed && operations.observeOperations(operationFilter).first().isNotEmpty()) {
                    local.update { it.copy(confirm = form) }
                    return@exclusively
                }
                val input = result.input.copy(archived = account.archived)
                val (bank, paymentSystem) = merged.rateSettings()
                var written = false
                val failure = try {
                    write {
                        accounts.update(accountId, input)
                        accounts.updateRateSettings(accountId, bank, paymentSystem)
                        val savings = merged.savingsOn()
                        if (savings != account.countInSavings) accounts.updateCountInSavings(accountId, savings)
                        if (result.goal != account.goal || result.loanPlan != account.loanPlan) {
                            accounts.updatePlanning(accountId, result.goal, result.loanPlan)
                        }
                    }.also { written = it == null }
                } finally {
                    if (!written && undoable) recordPartial(account.state())
                }
                if (failure == null) {
                    if (undoable) {
                        val before = account.state()
                        val after = accountState(input, bank to paymentSystem, merged.savingsOn(), result.goal, result.loanPlan)
                        record(before, after)
                    }
                    draft.clear()
                    answer(SaveResult.Saved(accountId))
                } else {
                    draft.refused = AccountField.CURRENCY.takeIf { failure is DomainException.Conflict }
                    answer(SaveResult.Failed(draft.refused))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                // [write] takes the rejections; this is for the rest, so that the save is still answered.
                messageChannel.send(AccountErrors.SAVE_FAILED)
                answer(SaveResult.Failed())
            }
        }
    }

    private fun record(before: AccountState, after: AccountState) {
        if (before != after) undo.record("Счёт изменён", "Вернули: счёт «${before.name}»") { undoAccountEdit(accounts, accountId, before, after) }
    }

    /** A save that failed halfway: what did get written needs its step, or Ctrl/Cmd+Z would take back the edit before. */
    private suspend fun recordPartial(before: AccountState) {
        val now = accounts.observeAccount(accountId).first()?.state() ?: return
        record(before, now)
    }

    private fun answer(result: SaveResult) {
        resultChannel.trySend(result)
    }

    fun archive() = setArchived(true)

    fun unarchive() = setArchived(false)

    /** «Скрыть счёт» and «Вернуть счёт» of the card of a wide window, taken back from the history. */
    fun setArchivedInCard(archived: Boolean) = setArchived(archived, undoable = true)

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

    private fun setArchived(archived: Boolean, undoable: Boolean = false) {
        exclusively {
            val account = accounts.observeAccount(accountId).first() ?: return@exclusively
            val failure = write { accounts.update(accountId, account.toInput(archived = archived)) }
            if (failure == null && undoable && account.archived != archived) {
                val before = account.state()
                undo.record(if (archived) "Счёт скрыт" else "Счёт снова в списке", "Счёт «${account.name}» снова ${if (archived) "в списке" else "скрыт"}") {
                    undoAccountEdit(accounts, accountId, before, before.copy(archived = archived))
                }
            }
        }
    }

    /** Runs [action] unless another save or archive is in progress; a second call meanwhile is ignored. */
    private fun exclusively(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                // Leaving the card right after a write must not lose its step.
                withContext(NonCancellable) { action() }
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
        val WATCHED_CURRENCY = CurrencyCode("USD")
        val EARLIEST = LocalDate(1900, 1, 1)
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
