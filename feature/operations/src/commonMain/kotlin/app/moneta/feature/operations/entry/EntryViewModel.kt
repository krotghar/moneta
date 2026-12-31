package app.moneta.feature.operations.entry

import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.DraftBudget
import app.moneta.core.budget.DraftChange
import app.moneta.core.model.common.AuthorDirectory
import app.moneta.core.model.common.DefaultAccountPreference
import app.moneta.core.model.account.DefaultAccount
import app.moneta.core.model.common.RecordMeta
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.goal.AccountGoals
import app.moneta.core.model.account.goal.GoalLedger
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.isOneTime
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagId
import app.moneta.core.rates.AmountPrefill
import app.moneta.core.rates.BankRatesRefresher
import app.moneta.core.rates.Conversion
import app.moneta.core.rates.PrefillDirection
import app.moneta.core.rates.PrefillResult
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RatesCalendar
import app.moneta.feature.operations.deletion.OperationDeletion
import app.moneta.feature.operations.entry.debt.DebtEntryTarget
import app.moneta.feature.operations.entry.logic.AmountCaret
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.positionIn
import app.moneta.feature.operations.entry.logic.GoalChoice
import app.moneta.feature.operations.entry.logic.GoalPick
import app.moneta.feature.operations.entry.logic.GoalRowUi
import app.moneta.feature.operations.entry.logic.GoalSide
import app.moneta.feature.operations.entry.logic.AmountResult
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.BudgetState
import app.moneta.feature.operations.entry.logic.CategoryGrid
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.CategoryRule
import app.moneta.feature.operations.entry.logic.EntryDefaults
import app.moneta.feature.operations.entry.logic.EntryDraft
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.entry.logic.EntryResult
import app.moneta.feature.operations.entry.logic.EnvelopeLine
import app.moneta.feature.operations.entry.logic.PostChange
import app.moneta.feature.operations.entry.logic.AccountMoney
import app.moneta.feature.operations.entry.logic.MoneyCarry
import app.moneta.feature.operations.entry.logic.PrefillKey
import app.moneta.feature.operations.entry.logic.PrefillState
import app.moneta.feature.operations.entry.logic.PurchaseMoney
import app.moneta.feature.operations.entry.logic.AccountPaid
import app.moneta.feature.operations.entry.logic.RATE_SEARCH_MESSAGE
import app.moneta.feature.operations.entry.logic.RecountRequest
import app.moneta.feature.operations.entry.logic.SaveWay
import app.moneta.feature.operations.entry.logic.postChange
import app.moneta.feature.operations.entry.logic.postDate
import app.moneta.feature.operations.entry.logic.postDraft
import app.moneta.feature.operations.entry.logic.carriedTo
import app.moneta.feature.operations.entry.logic.postedOn
import app.moneta.feature.operations.entry.logic.recordedText
import app.moneta.feature.operations.entry.logic.recounted
import app.moneta.feature.operations.entry.logic.withAmountsOf
import app.moneta.feature.operations.entry.logic.withHiddenPayeeOf
import app.moneta.feature.operations.picker.PayeePick
import app.moneta.feature.operations.table.TAG_DROPPED
import app.moneta.feature.operations.table.goneText
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.yearMonth

private const val STOP_TIMEOUT_MILLIS = 5_000L

/** The original amount is typed digit by digit: the rate service is asked once the typing pauses. */
private const val PREFILL_DEBOUNCE_MILLIS = 400L
private const val GRID_DEBOUNCE_MILLIS = 400L

private const val ALREADY_POSTED_MESSAGE = "Уже проведена"
private const val SAVE_FAILED_MESSAGE = "Не удалось сохранить операцию"

private const val GOAL_LINK_FAILED_MESSAGE = "Операция сохранена, но цель не выбрана — цель удалили"

private const val RATE_PENDING_MESSAGE = "Ищем курс — подождите или введите сумму в валюте счёта"

/** Quick entry, editing and deleting of one operation, and «Провести» of a recurring rule, by [target]. */
internal class EntryViewModel(
    private val target: EntryTarget,
    private val operations: OperationRepository,
    private val recurring: RecurringOperationRepository,
    accounts: AccountRepository,
    categories: CategoryRepository,
    payees: PayeeRepository,
    private val tags: TagRepository,
    private val rateConverter: RateConverter,
    private val clock: Clock,
    private val deletion: OperationDeletion,
    private val amountPrefill: AmountPrefill,
    private val bankRatesRefresher: BankRatesRefresher,
    authors: AuthorDirectory = AuthorDirectory.None,
    private val defaultAccount: DefaultAccountPreference = DefaultAccountPreference.None,
    private val budget: BudgetService? = null,
    private val goals: SavingsGoalRepository? = null,
) : ViewModel() {

    /**
     * The goal the operation goes to on [side]; [selected] null — «Не разложено». [write] — the link is saved: always
     * for a new operation, for an edited one only after a pick on this side, so opening and saving it changes nothing.
     */
    private data class GoalView(val side: GoalSide, val selected: SavingsGoalId?, val row: GoalRowUi, val write: Boolean)

    private sealed interface Load {
        data object Loading : Load
        data object Ready : Load
        data object NotFound : Load
        data object Debt : Load
    }

    private data class ConversionKey(val amount: Money, val target: CurrencyCode, val date: LocalDate)

    private data class Snapshot(
        val load: Load,
        val draft: EntryDraft?,
        val data: EntryData?,
        val converted: Money?,
        val keypadVisible: Boolean,
    )

    private data class PrefillRequest(val key: PrefillKey, val tick: Int)

    private data class BudgetRequest(val month: YearMonth, val change: DraftChange)

    private val editId: OperationId? = (target as? EntryTarget.Edit)?.id
    private val post: EntryTarget.Post? = target as? EntryTarget.Post
    private val prefilled: EntryTarget.Prefilled? = target as? EntryTarget.Prefilled

    /** The amount came with the form, it was not typed next to the account: on another currency it is counted anew. */
    private val readyMoney: Boolean = editId != null || post != null || prefilled != null

    /** The rule being posted, once loaded. */
    private var rule: RecurringOperation? = null

    /** Set with [Load.Debt]: the debt screen takes over with this target. */
    private var debtTarget: DebtEntryTarget? = null
    private val rememberAmount = MutableStateFlow(false)

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    private val closedChannel = Channel<Unit>(Channel.BUFFERED)
    private val load = MutableStateFlow<Load>(Load.Loading)
    private val draft = MutableStateFlow<EntryDraft?>(null)
    private val keypad = MutableStateFlow(editId == null)
    private val prefillState = MutableStateFlow<PrefillState>(PrefillState.Idle)
    private val refreshTick = MutableStateFlow(0)
    private val accountsExpanded = MutableStateFlow(false)

    /** The amount the category grid is ordered by: follows the draft after a pause in typing. */
    private val gridAmount = MutableStateFlow(AmountExpression())

    /** The payee of the loaded operation if it was an income: the only payee an income may keep (its field is hidden). */
    private var loadedIncomePayee: PayeeId? = null

    /** The operation an edit was loaded from: [refreshIfChanged] compares it with the stored one. */
    private var loadedOperation: Operation? = null
    private val refreshedBanks = mutableSetOf<Bank>()
    private val writing = MutableStateFlow(false)

    /** A save or a deletion is under way, or done: the screen is about to close. */
    val saving: StateFlow<Boolean> = writing

    private var busy: Boolean
        get() = writing.value
        set(value) {
            writing.value = value
        }

    private val data: StateFlow<EntryData?> = combine(
        combine(
            accounts.observeAccounts(includeArchived = true),
            operations.observeOperations(),
            categories.observeCategories(includeArchived = true),
        ) { accountList, operationList, categoryList -> Triple(accountList, operationList, categoryList) },
        combine(payees.observePayees(), tags.observeTags(includeArchived = true), accounts.observeBalances(asOf = today())) { payeeList, tagList, balances ->
            Triple(payeeList, tagList, balances.associate { it.accountId to it.balance })
        },
    ) { (accountList, operationList, categoryList), (payeeList, tagList, balances) ->
        EntryData(accountList, operationList, categoryList, payeeList, tagList, balances)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val dayConverted: Flow<Money?> = combine(draft, data) { current, loaded ->
        if (current != null && loaded != null) conversionKey(current, loaded) else null
    }.distinctUntilChanged().mapLatest { key ->
        if (key == null) {
            null
        } else {
            try {
                (rateConverter.convert(key.amount, key.target, key.date) as? Conversion.Converted)?.result
            } catch (_: ArithmeticException) {
                null
            }
        }
    }

    /** The month of the draft and what saving it changes; a draft without a valid amount changes nothing yet. */
    private val budgetRequest: StateFlow<BudgetRequest?> = combine(draft, data) { current, loaded ->
        if (current == null || loaded == null) {
            null
        } else {
            val input = (current.toInput(loaded.accounts, editId != null) as? EntryResult.Valid)?.input
            BudgetRequest(current.date.yearMonth, if (input == null) DraftChange.NONE else DraftChange(editId, input))
        }
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * The month of the draft with the draft counted in: the envelope row of the amount field (8.1). A failure of the
     * budget takes only the row away, not the entry screen.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val budgetState: Flow<BudgetState> = budgetRequest.map { it?.month }.distinctUntilChanged().flatMapLatest { month ->
        if (month == null || budget == null) {
            flowOf(BudgetState.Counted(null))
        } else {
            budget.observeDraft(month, budgetRequest.filterNotNull().filter { it.month == month }.map { it.change })
                .map<DraftBudget?, BudgetState> { BudgetState.Counted(it) }
                .onStart { emit(BudgetState.Pending) }
        }
    }.catch { emit(BudgetState.Counted(null)) }

    private val loadedMeta = MutableStateFlow<RecordMeta?>(null)

    /** The goal the entry was opened for: not something the user has typed. */
    private val firstGoal: GoalPick? = (target as? EntryTarget.NewOfKind)?.run { goalId?.let { goal -> toAccountId?.let { GoalPick(it, goal) } } }

    private val goalPick = MutableStateFlow(firstGoal)

    /** The payee the switch to an income has filled in: not something the user has chosen. */
    private var autoPayee: PayeeId? = null

    /** The draft as loaded, defaults included: [edited] is the difference from it. */
    private val loadedDraft = MutableStateFlow<EntryDraft?>(null)

    /** Something typed or chosen would be lost on leaving. */
    val edited: StateFlow<Boolean> = combine(draft, loadedDraft, goalPick) { current, loaded, goal ->
        current != null && loaded != null && (current.typed(autoPayee) != loaded.asOfKind(current.kind).typed(null) || goal != firstGoal)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** The goal the edited operation was linked to when the screen opened. */
    private val linkedGoal = MutableStateFlow<SavingsGoalId?>(null)

    private val accountGoals: Flow<Map<AccountId, AccountGoals>> = if (goals == null) {
        flowOf(emptyMap())
    } else {
        combine(goals.observeGoals(), goals.observeMoves(), data.filterNotNull()) { goalList, moves, loaded ->
            val byId = loaded.operations.associateBy { it.id }
            // Goals belong to accounts outside the budget; the edited operation's own move is left out of what it shows.
            val offBudget = loaded.accounts.filter { !it.inBudget }.map { it.id }.toSet()
            val others = moves.filter { editId == null || it.operationId != editId }
            goalList.map { it.accountId }.distinct().filter { it in offBudget }.associateWith { id ->
                GoalLedger.of(id, loaded.balances[id]?.amountMinor ?: 0L, goalList, others, byId, today(), needStepMinor = 1L)
            }
        }.catch { emit(emptyMap()) }
    }

    /** «В цель» / «Из цели» of the draft (8.7); null while its accounts have no open goals. */
    private val goalView: StateFlow<GoalView?> = combine(accountGoals, draft, data, goalPick, linkedGoal) { byAccount, current, loaded, pick, linked ->
        if (current == null || loaded == null) return@combine null
        val side = GoalChoice.side(current.kind, current.accountId, current.toAccountId, byAccount) ?: return@combine null
        val accountGoalsNow = byAccount.getValue(side.accountId)
        val currency = loaded.accounts.firstOrNull { it.id == side.accountId }?.currency ?: return@combine null
        val picked = pick?.takeIf { it.accountId == side.accountId }
        val selected = GoalChoice.resolve(side, picked, linked, accountGoalsNow, defaultToSingle = editId == null)
        val input = (current.toInput(loaded.accounts, editId != null) as? EntryResult.Valid)?.input
        val effect = input?.let { GoalLedger.effectOn(it.details, side.accountId) } ?: 0L
        GoalView(side, selected, GoalChoice.row(side, selected, accountGoalsNow, currency, effect), write = editId == null || picked != null)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val state: StateFlow<EntryUiState> = combine(
        combine(load, draft, data, dayConverted, keypad) { loadState, current, loaded, converted, keypadVisible ->
            Snapshot(loadState, current, loaded, converted, keypadVisible)
        },
        prefillState,
        accountsExpanded,
        rememberAmount,
        gridAmount,
    ) { (loadState, current, loaded, converted, keypadVisible), prefill, expanded, remember, gridAmountNow ->
        when (loadState) {
            Load.Loading -> EntryUiState.Loading
            Load.NotFound -> EntryUiState.NotFound
            Load.Debt -> EntryUiState.Debt(requireNotNull(debtTarget))
            Load.Ready ->
                if (current == null || loaded == null) {
                    EntryUiState.Loading
                } else {
                    EntryUiMapper.ready(
                        current, loaded, editId != null, converted, today(), keypadVisible, prefill, expanded,
                        post = rule?.let { PostContext(it, requireNotNull(post).occurrenceDate, remember) },
                        stored = editId?.let { id -> loaded.operations.firstOrNull { it.id == id } },
                        gridAmount = gridAmountNow,
                    )
                }
        }
    }.combine(budgetState) { state, budgetNow ->
        // A separate step: a counted budget fills the row without mapping the whole screen again.
        if (state is EntryUiState.Ready) state.withEnvelope(EnvelopeLine.fill(state.envelopeSpec, budgetNow)).copy(envelopes = EnvelopeLine.left(budgetNow)) else state
    }.combine(
        combine(loadedMeta, authors.observeNames()) { meta, names -> meta?.let { recordedText(it.createdAt, names[it.authorId], today()) } },
    ) { state, recorded ->
        if (state is EntryUiState.Ready && recorded != null) state.copy(recorded = recorded) else state
    }.combine(goalView) { state, goal ->
        if (state is EntryUiState.Ready && goal != null) state.copy(goalRow = goal.row) else state
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), EntryUiState.Loading)

    val messages: Flow<String> = messageChannel.receiveAsFlow()

    /** The screen is done (saved or deleted) and goes back. */
    val closed: Flow<Unit> = closedChannel.receiveAsFlow()

    init {
        viewModelScope.launch { initialize() }
        trackPrefill()
        trackRecount()
        trackGridAmount()
    }

    /**
     * The edit is shown again after another screen (the right column of a wide window keeps it): an operation changed
     * meanwhile is loaded anew — saving the old form would undo the change; a deleted one closes the screen.
     */
    fun refreshIfChanged() {
        val id = editId ?: return
        val known = loadedOperation ?: return
        if (busy) return
        viewModelScope.launch {
            val stored = operations.observeOperation(id).first()
            when {
                stored == null -> closedChannel.send(Unit)
                stored != known -> {
                    load.value = Load.Loading
                    goalPick.value = firstGoal
                    initialize()
                }
            }
        }
    }

    /** The first ready state already has the grid ordered by the amount of the draft: no pause, no animation. */
    private fun markReady() {
        draft.value?.let { gridAmount.value = it.amount }
        loadedDraft.value = draft.value
        load.value = Load.Ready
    }

    private suspend fun initialize() {
        val loaded = data.filterNotNull().first()
        if (post != null) {
            val posted = recurring.observeRecurringOperation(post.recurringId).first()
            if (posted?.details is OperationDetails.Debt) {
                debtTarget = DebtEntryTarget.Post(post.recurringId, post.occurrenceDate, post.editPlanned)
                load.value = Load.Debt
                return
            }
            val fromRule = posted?.let { postDraft(it, postDate(it, post.occurrenceDate, today(), post.editPlanned), loaded.accounts) }
            if (posted == null || fromRule == null) {
                load.value = Load.NotFound
            } else {
                rule = posted
                draft.value = fromRule
                markReady()
            }
            return
        }
        if (target is EntryTarget.Drafted) {
            val typed = target.draft
            loadedIncomePayee = typed.payeeId.takeIf { typed.kind == EntryKind.Income }
            draft.value = typed
            markReady()
            loadedDraft.value = EntryDraft.empty(today(), typed.accountId, null)
            return
        }
        if (prefilled != null) {
            val fromRow = prefilledDraft(prefilled, loaded)
            if (fromRow == null) {
                load.value = Load.NotFound
            } else {
                draft.value = fromRow
                markReady()
            }
            return
        }
        if (editId == null) {
            val wanted = (target as? EntryTarget.NewOfKind)?.accountId
            val account = loaded.accounts.firstOrNull { it.id == wanted && !it.archived }
                ?: DefaultAccount.of(loaded.accounts, defaultAccount.observe().first(), loaded.operations, today())
            draft.value = EntryDraft.empty(today(), account?.id, null)
            (target as? EntryTarget.NewOfKind)?.let { setKind(it.kind) }
            (target as? EntryTarget.NewOfKind)?.toAccountId
                ?.takeIf { wanted -> loaded.accounts.any { it.id == wanted && !it.archived } }
                ?.let { selectToAccount(it) }
            (target as? EntryTarget.NewOfKind)?.categoryId?.let { selectCategory(it) }
            markReady()
            return
        }
        val operation = operations.observeOperation(editId).first()
        if (operation == null) {
            load.value = Load.NotFound
            return
        }
        if (operation.details is OperationDetails.Debt) {
            debtTarget = DebtEntryTarget.Edit(editId)
            load.value = Load.Debt
            return
        }
        loadedMeta.value = operation.meta
        linkedGoal.value = goals?.goalOf(editId)
        val existing = EntryDraft.fromOperation(operation, loaded.accounts)
        if (existing == null) {
            load.value = Load.NotFound
        } else {
            loadedIncomePayee = existing.payeeId.takeIf { existing.kind == EntryKind.Income }
            loadedOperation = operation
            draft.value = existing
            markReady()
        }
    }

    /**
     * The draft of a bank statement row: the account, the kind, the amounts and the date come from the row; the category
     * is not chosen. `null` when the account is gone or archived.
     */
    private fun prefilledDraft(target: EntryTarget.Prefilled, loaded: EntryData): EntryDraft? {
        if (loaded.accounts.none { it.id == target.accountId && !it.archived }) return null
        val source = if (target.original != null) ConversionSource.BANK_CARD else null
        val details = when (target.kind) {
            EntryKind.Expense -> OperationDetails.Expense(target.accountId, target.amountMinor, null, null, target.original, source)
            EntryKind.Income -> OperationDetails.Income(target.accountId, target.amountMinor, null, null, target.original, source)
            EntryKind.Transfer -> return null
        }
        return EntryDraft.fromDetails(details, target.date, target.comment, emptySet(), loaded.accounts)
    }

    /** «Не сохранять»: back to what was loaded. */
    fun discard() {
        goalPick.value = firstGoal
        rememberAmount.value = false
        autoPayee = null
        draft.value = loadedDraft.value ?: return
    }

    /** Without what fills itself in: an amount counted by the rate, the focus, the order of the tiles. */
    private fun EntryDraft.typed(filled: PayeeId?): EntryDraft = copy(
        payeeId = payeeId.takeUnless { it == filled },
        focusedField = AmountSlot.From,
        categoryOrder = null,
        pristine = false,
        conversionSource = null,
        // Where the cursor stands is not an edit.
        caret = null,
        carry = MoneyCarry(),
        purchaseBefore = null,
        paidBefore = null,
        toAccountId = toAccountId.takeIf { kind == EntryKind.Transfer },
        toAmount = if (currency != null && !accountAmountManual) AmountExpression() else toAmount,
    )

    /** The choice of a kind alone is no edit of a new operation: it is compared with what the switch itself makes of the loaded one. */
    private fun EntryDraft.asOfKind(kind: EntryKind): EntryDraft {
        if (editId != null || post != null || this.kind == kind) return this
        return data.value?.let { switched(this, kind, it) } ?: this
    }

    fun setKind(kind: EntryKind) = change { old, loaded ->
        if (old.kind == kind || post != null) return@change old
        var next = switched(old, kind, loaded)
        if (kind == EntryKind.Income) {
            next = next.copy(payeeId = loadedIncomePayee)
            autoPayee = loadedIncomePayee
        }
        next
    }

    private fun switched(old: EntryDraft, kind: EntryKind, loaded: EntryData): EntryDraft {
        var next = old.copy(kind = kind, focusedField = AmountSlot.From)
        if (old.currency != null) {
            next = when {
                kind == EntryKind.Transfer -> next.inAccountCurrency(loaded)
                old.accountAmountManual -> next.copy(pristine = false)
                else -> next.withFreshRate()
            }
        }
        val from = loaded.accounts.firstOrNull { it.id == old.accountId }
        if (kind == EntryKind.Transfer && from != null && (old.toAccountId == null || old.toAccountId == from.id)) {
            next = next.copy(toAccountId = EntryDefaults.defaultTransferTarget(from, loaded.accounts, loaded.operations)?.id)
        }
        return next.fitted(loaded).reconciled(old, loaded)
    }

    fun onKey(key: KeypadKey) = change { old, loaded ->
        val slot = effectiveSlot(old, loaded)
        val digits = minorDigits(old, loaded, slot)
        val edit = old.amountOf(slot).edit(key, digits, old.caret.positionIn(slot, old.amountOf(slot)))
        val caret = edit.caret?.let { AmountCaret(slot, edit.amount, it) }
        // A key without effect is not typing: the rate and the source of the amounts stay.
        if (edit.amount == old.amountOf(slot)) return@change old.copy(caret = caret)
        old.typedInto(slot, edit.amount, caret, loaded)
    }

    /** Ctrl/Cmd+V into the amount the keypad types into; a text that is not an amount changes nothing. */
    fun paste(text: String) = change { old, loaded ->
        val slot = effectiveSlot(old, loaded)
        val account = accountOf(if (slot == AmountSlot.From) old.accountId else old.toAccountId, loaded)
        val currency = when {
            !isForeign(old, loaded) -> account?.currency
            slot == AmountSlot.From -> old.currency
            else -> accountOf(old.accountId, loaded)?.currency
        }
        val amount = old.amountOf(slot)
        val edit = amount.pasted(text, minorDigits(old, loaded, slot), currency ?: CurrencyCode("XXX"), old.caret.positionIn(slot, amount))
            ?: return@change old
        old.typedInto(slot, edit.amount, edit.caret?.let { AmountCaret(slot, edit.amount, it) }, loaded)
    }

    private fun EntryDraft.typedInto(slot: AmountSlot, typed: AmountExpression, at: AmountCaret?, loaded: EntryData): EntryDraft =
        if (slot == AmountSlot.From) {
            copy(amount = typed, caret = at, pristine = false)
        } else {
            copy(toAmount = typed, caret = at).withTypedAccountAmount(this, loaded)
        }

    fun clearAmount() = change { old, loaded ->
        val slot = effectiveSlot(old, loaded)
        if (old.amountOf(slot) == AmountExpression()) return@change old.copy(caret = null)
        if (slot == AmountSlot.From) {
            old.copy(amount = old.amount.cleared(), caret = null, pristine = false)
        } else {
            old.copy(toAmount = old.toAmount.cleared(), caret = null).withTypedAccountAmount(old, loaded)
        }
    }

    /** «Ещё» on the account row: the non-budget accounts join the row. */
    fun expandAccounts() {
        accountsExpanded.value = true
    }

    /** A field of text takes the focus: the system keyboard comes, the keypad of amounts goes. */
    fun onCommentFocus(focused: Boolean) {
        if (focused) keypad.value = false
    }

    fun openKeypad() {
        keypad.value = true
        draft.update { it?.copy(caret = null) }
    }

    fun closeKeypad() {
        keypad.value = false
    }

    fun focus(slot: AmountSlot) {
        keypad.value = true
        change { old, _ -> old.copy(focusedField = slot, caret = null) }
    }

    /** A tap at [position] of the amount [value] shown in the field of [slot]. */
    fun placeCaret(slot: AmountSlot, value: String, position: Int) {
        keypad.value = true
        change { old, _ -> old.copy(focusedField = slot, caret = old.amountOf(slot).caretAt(slot, value, position)) }
    }

    fun selectAccount(id: AccountId) = change { old, loaded ->
        if (old.accountId == id) return@change old
        var next = old.copy(accountId = id)
        val from = loaded.accounts.firstOrNull { it.id == id }
        val previous = accountOf(old.accountId, loaded)
        if (readyMoney && old.kind != EntryKind.Transfer && from != null && previous != null && from.currency != previous.currency) {
            next = next.withPurchaseKept(previous.currency, from.currency)
        } else if (isForeign(old, loaded)) {
            if (readyMoney && from != null && from.currency != old.currency && old.toAmount == AmountExpression()) {
                // The rate is not known yet: what was paid is still counted, by the new account.
                next = next.withFreshRate()
            } else if (from == null || from.type != AccountType.CARD || from.currency == old.currency) {
                val keepsAccountAmount = from != null && from.type != AccountType.CARD && from.currency == previous?.currency
                next = next.withoutCurrency()
                if (keepsAccountAmount) next = next.copy(amount = old.toAmount)
            } else {
                next = next.withFreshRate()
            }
        }
        if (old.kind == EntryKind.Transfer && from != null && old.toAccountId == id) {
            next = next.copy(toAccountId = EntryDefaults.defaultTransferTarget(from, loaded.accounts, loaded.operations)?.id)
        }
        next.withMoneyCarried(old, loaded).fitted(loaded).reconciled(old, loaded)
    }

    fun selectToAccount(id: AccountId) = change { old, loaded ->
        if (old.toAccountId == id || old.accountId == id) {
            old
        } else {
            old.copy(toAccountId = id).withMoneyCarried(old, loaded).fitted(loaded).reconciled(old, loaded)
        }
    }

    private fun EntryDraft.withMoneyCarried(old: EntryDraft, loaded: EntryData): EntryDraft {
        if (!readyMoney || kind != EntryKind.Transfer) return this
        val now = AccountMoney(
            from = accountOf(old.accountId, loaded)?.currency ?: return this,
            to = accountOf(old.toAccountId, loaded)?.currency ?: return this,
            amount = old.amount,
            toAmount = old.toAmount,
        )
        val from = accountOf(accountId, loaded)?.currency ?: return this
        val carried = now.carriedTo(from, accountOf(toAccountId, loaded)?.currency, old.carry) ?: return this
        return copy(amount = carried.amount, toAmount = carried.toAmount, carry = carried.carry, caret = null)
    }

    /** What was paid stays what was paid: the amount in the currency of the new account is counted by the rate. */
    private fun EntryDraft.withPurchaseKept(from: CurrencyCode, to: CurrencyCode): EntryDraft {
        val before = purchaseBefore ?: PurchaseMoney(from, amount, toAmount, currency, accountAmountManual, conversionSource, pristine)
        if (before.accountCurrency == to) {
            return copy(
                amount = before.amount,
                toAmount = before.toAmount,
                currency = before.currency,
                accountAmountManual = before.accountAmountManual,
                conversionSource = before.conversionSource,
                pristine = before.pristine,
                purchaseBefore = null,
            )
        }
        val paid = currency ?: from
        val kept = if (paid == to) withoutCurrency() else copy(currency = paid, toAmount = AmountExpression()).withFreshRate()
        return kept.copy(focusedField = AmountSlot.From, caret = null, purchaseBefore = before)
    }

    fun swapAccounts() = change { old, loaded ->
        val swapped = old.copy(accountId = old.toAccountId, toAccountId = old.accountId)
        val recount = old.carry.recount?.let { it.copy(slot = if (it.slot == AmountSlot.From) AmountSlot.To else AmountSlot.From) }
        val withAmounts = if (isFx(old, loaded)) {
            swapped.copy(amount = old.toAmount, toAmount = old.amount, carry = MoneyCarry(recount = recount))
        } else {
            swapped.copy(carry = MoneyCarry())
        }
        withAmounts.fitted(loaded).reconciled(old, loaded)
    }

    fun selectCurrency(code: CurrencyCode) = change { old, loaded ->
        val account = accountOf(old.accountId, loaded)
        if (account == null || old.kind == EntryKind.Transfer) return@change old
        if ((old.currency ?: account.currency) == code) return@change old
        val next = if (code == account.currency) old.inAccountCurrency(loaded) else old.copy(currency = code).withFreshRate()
        val fitted = next.copy(focusedField = AmountSlot.From).fitted(loaded)
        if (code == account.currency) fitted else fitted.copy(paidBefore = AccountPaid(account.currency, old.paid(loaded), fitted.amount))
    }

    /** «Вернуть»: the amount in the account currency goes back to what the rate service suggested. */
    fun resetAccountAmount() = change { old, loaded ->
        val state = prefillState.value as? PrefillState.Ready ?: return@change old
        if (PrefillKey.of(old, accountOf(old.accountId, loaded)) != state.key) return@change old
        val digits = accountOf(old.accountId, loaded)?.let { CurrencyMinorUnits.of(it.currency) } ?: 2
        old.copy(
            toAmount = AmountExpression.ofMinor(state.prefill.amount.amountMinor, digits, padFraction = true),
            conversionSource = state.prefill.source,
            accountAmountManual = false,
            focusedField = AmountSlot.From,
        )
    }

    /**
     * Chooses the category; on an expense or income it is pinned to the first place of the grid, so the typed amount
     * no longer reorders the grid. Choosing the chosen one again changes nothing.
     */
    fun selectCategory(id: CategoryId?) = change { old, loaded -> old.selecting(id, loaded) }

    /** A tap on a grid tile: on an expense or income a tap on the chosen category clears the choice. */
    fun toggleCategory(id: CategoryId?) = change { old, loaded ->
        val mode = modeOf(old, loaded)
        if (id != null && old.categoryId == id && (mode == CategoryMode.Expense || mode == CategoryMode.Income)) {
            old.copy(categoryId = null, categoryOrder = null)
        } else {
            old.selecting(id, loaded)
        }
    }

    private fun EntryDraft.selecting(id: CategoryId?, loaded: EntryData): EntryDraft {
        val mode = modeOf(this, loaded)
        if (id == null || (mode != CategoryMode.Expense && mode != CategoryMode.Income)) return copy(categoryId = id)
        if (categoryId == id) return this
        val shown = EntryUiMapper.gridCategories(this, loaded, mode, gridAmount.value, accountOf(accountId, loaded), today()).map { it.id }
        return copy(categoryId = id, categoryOrder = CategoryGrid.pin(shown, id, EntryUiMapper.PICKER_SLOTS))
    }

    /** The payee never changes the category (6.8). */
    fun applyPayee(pick: PayeePick) = change { old, _ ->
        autoPayee = null
        old.copy(payeeId = pick.id)
    }

    fun clearPayee() = change { old, _ ->
        autoPayee = null
        old.copy(payeeId = null)
    }

    fun setTags(tagIds: Set<TagId>) = change { old, _ -> old.copy(tagIds = tagIds) }

    fun setComment(comment: String) = change { old, _ -> old.copy(comment = comment) }

    /** The switch «Новая сумма для следующих». */
    fun setRememberAmount(on: Boolean) {
        rememberAmount.value = on
    }

    /** What is typed so far, for another form to go on with; `null` before it is loaded. */
    val typed: EntryDraft? get() = draft.value

    /** The user has chosen another account than the form has opened with. */
    val accountChosen: Boolean get() = draft.value?.accountId != loadedDraft.value?.accountId

    /** Back from the debt form to [kind] with what was typed there; [amount] `null` — the same as here. */
    fun goOn(kind: EntryKind, date: LocalDate, accountId: AccountId?, amount: AmountExpression?, comment: String? = null) {
        accountId?.let(::selectAccount)
        setDate(date)
        if (amount != null) {
            change { old, _ ->
                val own = if (old.currency == null) old else old.withoutCurrency()
                own.copy(amount = amount, caret = null, focusedField = AmountSlot.From, carry = MoneyCarry(), pristine = false)
            }
        }
        comment?.let(::setComment)
        setKind(kind)
    }

    fun setDate(date: LocalDate) = change { old, _ -> if (old.date == date) old else old.copy(date = date, pristine = false) }

    fun save() {
        val current = draft.value ?: return
        val loaded = data.value ?: return
        if (busy) return
        if (isRateOutstanding(current, loaded)) {
            viewModelScope.launch { messageChannel.send(RATE_PENDING_MESSAGE) }
            return
        }
        if (current.carry.recount != null) {
            viewModelScope.launch { messageChannel.send(RATE_SEARCH_MESSAGE) }
            return
        }
        when (val result = current.toInput(loaded.accounts, isEdit = editId != null)) {
            is EntryResult.Invalid -> viewModelScope.launch { messageChannel.send(result.error.text) }
            is EntryResult.Valid -> {
                val typed = result.input
                val postedOn = loaded.operations.firstOrNull { it.id == editId }?.postedOn
                val way = SaveWay.of(typed.date, today(), editing = editId != null, posting = rule.takeIf { post != null }, postedOn)
                way.refusal?.let { text ->
                    viewModelScope.launch { messageChannel.send(text) }
                    return
                }
                val goal = goalView.value
                run(failure = ::saveErrorText) {
                    val input = typed.copy(details = typed.details.withHiddenPayeeOf(storedDetails()))
                    val saved: OperationId? = when (way) {
                        SaveWay.Create -> operations.create(input)
                        SaveWay.Plan -> recurring.create(OneTimePlan.input(input)).let { null }
                        SaveWay.Update -> requireNotNull(editId).also { operations.update(it, input) }
                        SaveWay.Replan -> recurring.plan(requireNotNull(editId), input).let { null }
                        SaveWay.Post -> requireNotNull(post).let {
                            recurring.post(it.recurringId, it.occurrenceDate, input, ruleUpdate(current, loaded))
                        }
                        SaveWay.Reschedule -> recurring.update(requireNotNull(post).recurringId, OneTimePlan.input(input)).let { null }
                        SaveWay.FuturePostRefused, SaveWay.FutureMoveRefused -> null
                    }
                    if (saved != null && goal != null && goal.write) linkGoal(saved, input.date, goal.selected)
                }
            }
        }
    }

    /**
     * Only when there is a goal to link or an earlier link to drop: an operation outside goals writes nothing. The
     * operation is already saved here, so a failed link only says so: the screen still closes, a second «Сохранить»
     * would make a copy.
     */
    private suspend fun linkGoal(id: OperationId, date: LocalDate, goalId: SavingsGoalId?) {
        val repository = goals ?: return
        if (goalId == null && linkedGoal.value == null) return
        try {
            repository.link(id, date, goalId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            messageChannel.send(GOAL_LINK_FAILED_MESSAGE)
        }
    }

    /** A goal of the «В цель» / «Из цели» row; null — «Не разложено». */
    fun selectGoal(goalId: SavingsGoalId?) {
        val side = goalView.value?.side ?: return
        goalPick.value = GoalPick(side.accountId, goalId)
    }

    /** The rule with the typed amounts, only while the switch is on and the amounts really differ from the rule's. */
    private suspend fun ruleUpdate(current: EntryDraft, loaded: EntryData): RecurringOperationInput? {
        val posted = rule?.takeUnless { it.isOneTime } ?: return null
        if (!rememberAmount.value) return null
        val now = recurring.observeRecurringOperation(posted.id).first() ?: return null
        if (postChange(current, loaded.accounts, now) !is PostChange.Differs) return null
        val typed = (current.toInput(loaded.accounts) as? EntryResult.Valid)?.input?.details ?: return null
        return now.toInput().let { it.copy(details = it.details.withAmountsOf(typed)) }
    }

    /** What the form was opened on, as it is now. */
    private suspend fun storedDetails(): OperationDetails? = when {
        post != null -> recurring.observeRecurringOperation(post.recurringId).first()?.details
        editId != null -> operations.observeOperation(editId).first()?.details
        else -> null
    }

    fun delete() {
        val id = editId ?: return
        if (busy) return
        busy = true
        deletion.delete(id)
        viewModelScope.launch { closedChannel.send(Unit) }
    }

    private fun run(failure: (DomainException) -> String, action: suspend () -> Unit) {
        busy = true
        viewModelScope.launch {
            try {
                action()
                closedChannel.send(Unit)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                // Anything, not only [DomainException]: the editor must not stay busy for good.
                if (error is DomainException.Conflict && post != null) {
                    // The occurrence was posted meanwhile (another screen, another device): there is nothing to enter here.
                    messageChannel.send(ALREADY_POSTED_MESSAGE)
                    closedChannel.send(Unit)
                    return@launch
                }
                busy = false
                if (error is DomainException.TagGone) dropGoneTags()
                messageChannel.send(if (error is DomainException) failure(error) else SAVE_FAILED_MESSAGE)
            }
        }
    }

    /** A deleted tag is not shown, so nobody could take it off. */
    private suspend fun dropGoneTags() {
        val live = tags.observeTags(includeArchived = true).first().mapTo(mutableSetOf()) { it.id }
        draft.update { it?.copy(tagIds = it.tagIds intersect live) }
    }

    private fun saveErrorText(error: DomainException): String = when (error) {
        is DomainException.TagGone -> TAG_DROPPED
        is DomainException.NotFound -> goneText(error)?.let { "$it — выберите заново" }
            ?: if (post != null) "Правило удалено — откройте заново" else "Операция удалена"
        is DomainException.InvalidInput -> "Проверьте суммы перевода"
        is DomainException.Conflict -> SAVE_FAILED_MESSAGE
    }

    private fun change(transform: (EntryDraft, EntryData) -> EntryDraft) {
        val loaded = data.value ?: return
        draft.update { old -> if (old == null) null else transform(old, loaded).withoutStaleAccountAmount(old, loaded).forgettingBefore(old) }
    }

    /** Typed over: the amounts from before the change of accounts no longer come back. */
    private fun EntryDraft.forgettingBefore(old: EntryDraft): EntryDraft {
        if (accountId != old.accountId || toAccountId != old.toAccountId) return this
        val amounts = amount != old.amount || toAmount != old.toAmount
        val purchase = amounts || currency != old.currency || date != old.date || kind != old.kind
        return copy(carry = if (amounts) MoneyCarry() else carry, purchaseBefore = purchaseBefore.takeUnless { purchase })
    }

    /** The amount in the account currency belongs to one key; once the key changes, the old amount is dropped at once. */
    private fun EntryDraft.withoutStaleAccountAmount(old: EntryDraft, loaded: EntryData): EntryDraft {
        if (old.pristine && !pristine && conversionSource == ConversionSource.IMPORT) return copy(conversionSource = ConversionSource.MANUAL)
        if (accountAmountManual || pristine || !isForeign(this, loaded)) return this
        val oldKey = PrefillKey.of(old, accountOf(old.accountId, loaded))
        if (PrefillKey.of(this, accountOf(accountId, loaded)) == oldKey) return this
        return copy(toAmount = AmountExpression(), conversionSource = null)
    }

    /** A foreign amount whose rate is still being looked up: saving now would store the amount of an older key. */
    private fun isRateOutstanding(current: EntryDraft, loaded: EntryData): Boolean {
        if (!isForeign(current, loaded) || current.accountAmountManual || current.pristine) return false
        val key = PrefillKey.of(current, accountOf(current.accountId, loaded)) ?: return false
        val state = prefillState.value as? PrefillState.Keyed
        return state == null || state is PrefillState.Loading || state.key != key
    }

    private fun today(): LocalDate = RatesCalendar.today(clock)

    private fun accountOf(id: AccountId?, loaded: EntryData): Account? = loaded.accounts.firstOrNull { it.id == id }

    private fun modeOf(current: EntryDraft, loaded: EntryData): CategoryMode =
        CategoryRule.modeFor(current.kind, accountOf(current.accountId, loaded), accountOf(current.toAccountId, loaded))

    private fun isFx(current: EntryDraft, loaded: EntryData): Boolean {
        if (current.kind != EntryKind.Transfer) return false
        val from = accountOf(current.accountId, loaded)
        val to = accountOf(current.toAccountId, loaded)
        return from != null && to != null && from.currency != to.currency
    }

    private fun isForeign(current: EntryDraft, loaded: EntryData): Boolean =
        PrefillKey.foreignCurrency(current, accountOf(current.accountId, loaded)) != null

    private fun effectiveSlot(current: EntryDraft, loaded: EntryData): AmountSlot =
        if (isFx(current, loaded) || isForeign(current, loaded)) current.focusedField else AmountSlot.From

    private fun minorDigits(current: EntryDraft, loaded: EntryData, slot: AmountSlot): Int {
        if (isForeign(current, loaded)) {
            val code = if (slot == AmountSlot.From) current.currency else accountOf(current.accountId, loaded)?.currency
            return code?.let { CurrencyMinorUnits.of(it) } ?: 2
        }
        val account = accountOf(if (slot == AmountSlot.From) current.accountId else current.toAccountId, loaded)
        return account?.let { CurrencyMinorUnits.of(it.currency) } ?: 2
    }

    /** Trims the typed amounts to the fraction digits of the chosen accounts, so the screen shows what is stored. */
    private fun EntryDraft.fitted(loaded: EntryData): EntryDraft {
        val accountDigits = accountOf(accountId, loaded)?.let { CurrencyMinorUnits.of(it.currency) } ?: 2
        val foreign = PrefillKey.foreignCurrency(this, accountOf(accountId, loaded))
        if (foreign != null) {
            return copy(amount = amount.truncated(CurrencyMinorUnits.of(foreign)), toAmount = toAmount.truncated(accountDigits))
        }
        return copy(
            amount = amount.truncated(accountDigits),
            toAmount = toAmount.truncated(accountOf(toAccountId, loaded)?.let { CurrencyMinorUnits.of(it.currency) } ?: 2),
        )
    }

    /** Back to one amount in the account currency; what was typed as the original stays as that amount. */
    private fun EntryDraft.withoutCurrency(): EntryDraft = copy(
        currency = null,
        toAmount = AmountExpression(),
        accountAmountManual = false,
        conversionSource = null,
        pristine = false,
    )

    /** Without the purchase: ready money is what the account paid, a typed number stays the number. */
    private fun EntryDraft.inAccountCurrency(loaded: EntryData): EntryDraft =
        if (readyMoney) withoutCurrency().copy(amount = paid(loaded), paidBefore = null) else withoutCurrency()

    /** What the account paid, not recounted from a number that was only given another currency. */
    private fun EntryDraft.paid(loaded: EntryData): AmountExpression {
        if (currency == null) return amount
        val before = paidBefore?.takeIf { !accountAmountManual && it.purchase == amount && it.accountCurrency == accountOf(accountId, loaded)?.currency }
        return before?.amount ?: toAmount
    }

    /** The purchase changed (kind, account, currency): the rate decides the amount in the account currency again. */
    private fun EntryDraft.withFreshRate(): EntryDraft = copy(accountAmountManual = false, conversionSource = null, pristine = false)

    /** The user typed the amount in the account currency: it is theirs now, no rate replaces it. */
    private fun EntryDraft.withTypedAccountAmount(old: EntryDraft, loaded: EntryData): EntryDraft =
        if (isForeign(old, loaded)) copy(accountAmountManual = true, conversionSource = ConversionSource.MANUAL, pristine = false) else this

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private fun trackPrefill() {
        viewModelScope.launch {
            combine(draft, data, refreshTick) { current, loaded, tick ->
                if (current == null || loaded == null) {
                    null
                } else {
                    PrefillKey.of(current, accountOf(current.accountId, loaded))?.let { PrefillRequest(it, tick) }
                }
            }.distinctUntilChanged()
                .onEach { request -> onPrefillRequest(request) }
                .debounce(PREFILL_DEBOUNCE_MILLIS)
                .mapLatest { request -> request?.let { fetchPrefill(it.key) } }
                .collect { result -> if (result != null) onPrefillResult(result) }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun trackRecount() {
        viewModelScope.launch {
            draft.map { it?.recountRequest() }.distinctUntilChanged()
                .mapLatest { request -> request?.let { it to amountPrefill.recounted(it) } }
                .collect { result ->
                    val (request, counted) = result ?: return@collect
                    draft.update { old ->
                        if (old == null || old.recountRequest() != request) return@update old
                        val carry = old.carry.copy(recount = null)
                        if (request.recount.slot == AmountSlot.From) old.copy(amount = counted, carry = carry) else old.copy(toAmount = counted, carry = carry)
                    }
                }
        }
    }

    private fun EntryDraft.recountRequest(): RecountRequest? {
        val recount = carry.recount ?: return null
        val pays = recount.slot == AmountSlot.From
        val account = (if (pays) accountId else toAccountId) ?: return null
        return RecountRequest(recount, account, date, if (pays) PrefillDirection.EXPENSE else PrefillDirection.INCOME)
    }

    @OptIn(FlowPreview::class)
    private fun trackGridAmount() {
        viewModelScope.launch {
            draft.filterNotNull().map { it.amount }.distinctUntilChanged().debounce(GRID_DEBOUNCE_MILLIS).collect { gridAmount.value = it }
        }
    }

    private fun onPrefillRequest(request: PrefillRequest?) {
        if (request != null) {
            prefillState.value = PrefillState.Loading(request.key)
            return
        }
        prefillState.value = PrefillState.Idle
        val loaded = data.value ?: return
        draft.update { old ->
            when {
                old == null || !isForeign(old, loaded) || old.accountAmountManual || old.pristine -> old
                old.toAmount == AmountExpression() && old.conversionSource == null -> old
                else -> old.copy(toAmount = AmountExpression(), conversionSource = null)
            }
        }
    }

    private suspend fun fetchPrefill(key: PrefillKey): PrefillState.Keyed = try {
        when (val result = amountPrefill.prefill(key.accountId, key.original, key.date, key.direction)) {
            is PrefillResult.Ready -> PrefillState.Ready(key, result.prefill)
            is PrefillResult.MissingRate -> PrefillState.Missing(key, result.currency, result.date)
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        PrefillState.Failed(key)
    }

    private fun onPrefillResult(result: PrefillState.Keyed) {
        val loaded = data.value ?: return
        val current = draft.value ?: return
        if (PrefillKey.of(current, accountOf(current.accountId, loaded)) != result.key) return
        prefillState.value = result
        if (result is PrefillState.Ready) refreshBankRatesIfMissing(result, loaded)
        draft.update { old ->
            when {
                old == null || PrefillKey.of(old, accountOf(old.accountId, loaded)) != result.key -> old
                old.accountAmountManual || old.pristine -> old
                result is PrefillState.Ready -> old.copy(
                    toAmount = AmountExpression.ofMinor(
                        result.prefill.amount.amountMinor,
                        CurrencyMinorUnits.of(result.prefill.amount.currency),
                        padFraction = true,
                    ),
                    conversionSource = result.prefill.source,
                )
                else -> old.copy(toAmount = AmountExpression(), conversionSource = null)
            }
        }
    }

    /** The account has a bank but its rate of the day is not saved yet: fetch the snapshots once and ask again. */
    private fun refreshBankRatesIfMissing(result: PrefillState.Ready, loaded: EntryData) {
        val bank = accountOf(result.key.accountId, loaded)?.rateBank ?: return
        val recent = result.key.date >= today().minus(DatePeriod(days = 1))
        if (result.prefill.bank != null || !recent || !refreshedBanks.add(bank)) return
        viewModelScope.launch {
            try {
                bankRatesRefresher.refreshIfStale()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                return@launch
            }
            refreshTick.update { it + 1 }
        }
    }

    /** No category and a grid by the amount when a change of kind or accounts switched the mode. */
    private fun EntryDraft.reconciled(old: EntryDraft, loaded: EntryData): EntryDraft {
        val newMode = modeOf(this, loaded)
        if (modeOf(old, loaded) == newMode) return this
        return copy(
            categoryId = null,
            categoryOrder = null,
        )
    }

    private fun conversionKey(current: EntryDraft, loaded: EntryData): ConversionKey? {
        if (!isFx(current, loaded)) return null
        val from = accountOf(current.accountId, loaded) ?: return null
        val to = accountOf(current.toAccountId, loaded) ?: return null
        val value = current.amount.evaluate(CurrencyMinorUnits.of(from.currency)) as? AmountResult.Value ?: return null
        return ConversionKey(Money(value.minor, from.currency), to.currency, current.date)
    }
}
