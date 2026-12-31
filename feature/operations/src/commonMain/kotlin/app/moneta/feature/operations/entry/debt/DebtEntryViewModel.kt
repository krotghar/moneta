package app.moneta.feature.operations.entry.debt

import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.DraftChange
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.operations.entry.logic.BudgetState
import app.moneta.feature.operations.entry.logic.EnvelopeLine
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.yearMonth
import kotlin.uuid.Uuid
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.isOneTime
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.operation.primaryAccountId
import app.moneta.feature.operations.entry.logic.SaveWay
import app.moneta.feature.operations.entry.logic.debtAmountDiffers
import app.moneta.feature.operations.entry.logic.debtPostDraft
import app.moneta.feature.operations.entry.logic.postDate
import app.moneta.feature.operations.entry.logic.postedOn
import app.moneta.feature.operations.entry.logic.recordedText
import app.moneta.feature.operations.entry.logic.withAmountsOf
import app.moneta.feature.operations.deletion.OperationDeletion
import app.moneta.feature.operations.entry.logic.AmountCaret
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.positionIn
import app.moneta.feature.operations.entry.logic.AccountMoney
import app.moneta.feature.operations.entry.logic.MoneyCarry
import app.moneta.feature.operations.entry.logic.RATE_SEARCH_MESSAGE
import app.moneta.feature.operations.entry.logic.RecountRequest
import app.moneta.feature.operations.entry.logic.carriedTo
import app.moneta.feature.operations.entry.logic.recounted
import app.moneta.core.rates.AmountPrefill
import app.moneta.core.rates.PrefillDirection
import app.moneta.feature.operations.table.TAG_DROPPED
import app.moneta.feature.operations.table.goneText
import app.moneta.core.model.account.DefaultAccount
import app.moneta.core.model.common.DefaultAccountPreference
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

private const val STOP_TIMEOUT_MILLIS = 5_000L

private const val ALREADY_POSTED_MESSAGE = "Уже проведена"
private const val SAVE_FAILED_MESSAGE = "Не удалось сохранить долг"

/** Quick entry, editing and deleting of one debt operation, by [target]. */
internal class DebtEntryViewModel(
    private val target: DebtEntryTarget,
    private val operations: OperationRepository,
    private val recurring: RecurringOperationRepository,
    accounts: AccountRepository,
    categories: CategoryRepository,
    private val payees: PayeeRepository,
    private val todaySource: TodaySource,
    private val deletion: OperationDeletion,
    private val amountPrefill: AmountPrefill,
    private val defaultAccount: DefaultAccountPreference = DefaultAccountPreference.None,
    private val budget: BudgetService? = null,
) : ViewModel() {

    private sealed interface Load {
        data object Loading : Load
        data object Ready : Load
        data object NotFound : Load
    }

    private val editId = (target as? DebtEntryTarget.Edit)?.id
    private val post = target as? DebtEntryTarget.Post
    private var rule: RecurringOperation? = null

    /** The operation an edit was loaded from: [refreshIfChanged] compares it with the stored one. */
    private var loadedOperation: Operation? = null
    private val rememberAmount = MutableStateFlow(false)
    private val firstPerson = (target as? DebtEntryTarget.New)?.payeeId

    private val load = MutableStateFlow<Load>(Load.Loading)
    private val draft = MutableStateFlow<DebtDraft?>(null)
    private val keypad = MutableStateFlow(editId == null)
    private val accountsExpanded = MutableStateFlow(false)
    private val today = MutableStateFlow<LocalDate?>(null)
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    private val closedChannel = Channel<Unit>(Channel.BUFFERED)
    private val writing = MutableStateFlow(false)

    /** A save or a deletion is under way, or done: the screen is about to close. */
    val saving: StateFlow<Boolean> = writing

    private var busy: Boolean
        get() = writing.value
        set(value) {
            writing.value = value
        }

    /** The draft as loaded, defaults included: [edited] is the difference from it. */
    private val loadedDraft = MutableStateFlow<DebtDraft?>(null)

    /** Something typed or chosen would be lost on leaving. */
    val edited: StateFlow<Boolean> = combine(draft, loadedDraft) { current, loaded -> current != null && loaded != null && current.typed() != loaded.typed() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val data: StateFlow<DebtEntryData?> = combine(
        accounts.observeAccounts(includeArchived = true),
        operations.observeOperations(),
        categories.observeCategories(includeArchived = true),
        payees.observePayees(),
    ) { accountList, operationList, categoryList, payeeList ->
        DebtEntryData(accountList, operationList, categoryList, payeeList)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val state: StateFlow<DebtEntryUiState> = combine(
        combine(load, draft, data, today) { loadState, current, loaded, day -> arrayOf(loadState, current, loaded, day) },
        keypad,
        accountsExpanded,
        rememberAmount,
    ) { parts, keypadVisible, expanded, remember ->
        val current = parts[1] as DebtDraft?
        val loaded = parts[2] as DebtEntryData?
        val day = parts[3] as LocalDate?
        when (parts[0] as Load) {
            Load.Loading -> DebtEntryUiState.Loading
            Load.NotFound -> DebtEntryUiState.NotFound
            Load.Ready ->
                if (current == null || loaded == null || day == null) {
                    DebtEntryUiState.Loading
                } else {
                    DebtEntryMapper.ready(
                        current, loaded, editId != null, editId, firstPerson, day, keypadVisible, expanded,
                        post = rule?.let { DebtPostContext(it, requireNotNull(post).occurrenceDate, remember) },
                    ).copy(recorded = loadedOperation?.let { recordedText(it.meta.createdAt, author = null, day) })
                }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), DebtEntryUiState.Loading)

    /** What is left in the envelopes in the month of the debt with it counted in, by the text of the id; counted only while collected. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val envelopesLeft: StateFlow<Map<String, Money>> = if (budget == null) {
        flowOf(emptyMap())
    } else {
        val changes = combine(draft.filterNotNull(), data.filterNotNull()) { current, loaded -> current.date.yearMonth to current.change(loaded) }.distinctUntilChanged()
        changes.map { it.first }.distinctUntilChanged()
            .flatMapLatest { month -> budget.observeDraft(month, changes.filter { it.first == month }.map { it.second }) }
            .map { EnvelopeLine.left(BudgetState.Counted(it)) }
            .catch { emit(emptyMap()) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyMap())

    /** A person who is not written yet does not matter to the budget. */
    private fun DebtDraft.change(loaded: DebtEntryData): DraftChange {
        val known = if (personId == null) copy(personId = PayeeId(Uuid.NIL)) else this
        val input = if (known.validate(loaded.accounts) == null) known.toInput(loaded.accounts, requireNotNull(known.personId), iReturn) else null
        return if (input == null) DraftChange.NONE else DraftChange(editId, input)
    }

    val messages: Flow<String> = messageChannel.receiveAsFlow()

    /** The screen is done (saved or deleted) and goes back. */
    val closed: Flow<Unit> = closedChannel.receiveAsFlow()

    init {
        viewModelScope.launch { initialize() }
        trackRecount()
    }

    private fun DebtDraft.typed(): DebtDraft = copy(caret = null, carry = MoneyCarry())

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
                    initialize()
                }
            }
        }
    }

    private fun markReady() {
        loadedDraft.value = draft.value
        load.value = Load.Ready
    }

    /** «Не сохранять»: back to what was loaded. */
    fun discard() {
        rememberAmount.value = false
        draft.value = loadedDraft.value ?: return
    }

    private suspend fun initialize() {
        val loaded = data.filterNotNull().first()
        val day = todaySource.observeToday().first()
        today.value = day
        if (post != null) {
            val posted = recurring.observeRecurringOperation(post.recurringId).first()
            val fromRule = posted?.let { debtPostDraft(it, postDate(it, post.occurrenceDate, day, post.editPlanned), loaded.accounts) }
            if (posted == null || fromRule == null) {
                load.value = Load.NotFound
            } else {
                rule = posted
                draft.value = fromRule
                markReady()
            }
            return
        }
        if (editId == null) {
            val account = DefaultAccount.of(loaded.accounts, defaultAccount.observe().first(), loaded.operations, day)
            val kind = (target as DebtEntryTarget.New).kind ?: DebtEntryKind.GIVE
            val created = DebtDraft(kind, firstPerson, null, account?.id, AmountExpression(), day, null)
            draft.value = if (kind == DebtEntryKind.RETURN) created.openedAsReturn(loaded, day) else created
            markReady()
            return
        }
        val operation = operations.observeOperation(editId).first()
        val details = operation?.details as? OperationDetails.Debt
        if (operation == null || details == null) {
            load.value = Load.NotFound
            return
        }
        loadedOperation = operation
        val account = loaded.accounts.firstOrNull { it.id == details.accountId }
        val digits = account?.let { CurrencyMinorUnits.of(it.currency) } ?: 2
        draft.value = DebtDraft(
            kind = if (details.direction == DebtDirection.GIVEN) DebtEntryKind.GIVE else DebtEntryKind.TAKE,
            personId = details.counterpartyId,
            newPersonName = null,
            accountId = details.accountId,
            amount = AmountExpression.ofMinor(details.amountMinor, digits),
            date = operation.date,
            categoryId = details.categoryId,
            comment = operation.comment,
            tagIds = operation.tagIds,
        )
        markReady()
    }

    /** The side of the button «Вернул» or «Вернули» of the person, on an account in the currency of such a debt. */
    private fun DebtDraft.openedAsReturn(loaded: DebtEntryData, day: LocalDate): DebtDraft {
        val person = DebtEntryMapper.person(loaded, personId, day, except = null)
        val iReturn = person?.userReturns == true
        val currencies = with(DebtEntryMapper) { person?.debtsOf(iReturn).orEmpty() }.map { it.currency }
        val fitting = loaded.accounts.filter { !it.archived && it.currency in currencies }
        val account = fitting.firstOrNull { it.id == accountId } ?: fitting.firstOrNull { it.inBudget } ?: fitting.firstOrNull()
        return copy(iReturn = iReturn, accountId = account?.id ?: accountId)
    }

    /** [settledSide] — for a person without open debts. */
    private fun DebtDraft.withReturnSide(settledSide: Boolean = false): DebtDraft {
        val loaded = data.value
        val day = today.value
        if (kind != DebtEntryKind.RETURN || loaded == null || day == null) return this
        val currency = loaded.accounts.firstOrNull { it.id == accountId }?.currency
        val person = DebtEntryMapper.person(loaded, personId, day, editId)
        return copy(iReturn = if (person == null || person.settled) settledSide else DebtEntryMapper.iOwe(person, currency))
    }

    fun setSegment(index: Int) = change { old ->
        val next = old.withKind(DebtEntryKind.entries[index])
        if (next == old) old else next.withReturnSide()
    }

    fun selectPerson(id: PayeeId) = change { it.withPerson(id, null) }

    private fun DebtDraft.withPerson(id: PayeeId?, newName: String?): DebtDraft {
        val next = copy(personId = id, newPersonName = newName)
        return if (id == personId) next else next.withReturnSide(settledSide = iReturn)
    }

    /** The name from the «Новый» dialog: the person is created on save, or an existing one with this name is taken. */
    fun addPerson(name: String) {
        val trimmed = name.trim()
        viewModelScope.launch {
            val existing = payees.findByName(trimmed)
            change { it.withPerson(existing, trimmed.takeIf { existing == null }) }
        }
    }

    fun selectAccount(id: AccountId) = change { old ->
        val accounts = data.value?.accounts.orEmpty()
        val currency = accounts.firstOrNull { it.id == id }?.currency
        val previous = accounts.firstOrNull { it.id == old.accountId }?.currency
        // The amount of a new debt is typed next to its account; a ready one is the same money on any account.
        val carried = if (target !is DebtEntryTarget.New && currency != null && previous != null) {
            AccountMoney(previous, null, old.amount, AmountExpression()).carriedTo(currency, null, old.carry)
        } else {
            null
        }
        if (carried != null) {
            old.copy(accountId = id, amount = carried.amount, carry = carried.carry, caret = null)
        } else {
            old.copy(accountId = id, amount = old.amount.truncated(currency?.let { CurrencyMinorUnits.of(it) } ?: 2))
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
                        if (old == null || old.recountRequest() != request) old else old.copy(amount = counted, carry = old.carry.copy(recount = null))
                    }
                }
        }
    }

    private fun DebtDraft.recountRequest(): RecountRequest? {
        val recount = carry.recount ?: return null
        val gives = kind.direction(iReturn) == DebtDirection.GIVEN
        return RecountRequest(recount, accountId ?: return null, date, if (gives) PrefillDirection.EXPENSE else PrefillDirection.INCOME)
    }

    /** The switch «Новая сумма для следующих». */
    fun setRememberAmount(on: Boolean) {
        rememberAmount.value = on
    }

    fun expandAccounts() {
        accountsExpanded.value = true
    }

    fun selectCategory(id: CategoryId?) = change { it.copy(categoryId = id) }

    /** The typed amount and account as they are now. */
    val typed: DebtDraft? get() = draft.value

    /** «Сохранить» with a name still in its field: the person is settled before the write. */
    fun saveWithPerson(name: String) {
        val trimmed = name.trim()
        viewModelScope.launch {
            val existing = payees.findByName(trimmed)
            change { it.withPerson(existing, trimmed.takeIf { _ -> existing == null && trimmed.isNotEmpty() }) }
            save()
        }
    }

    /** Also while the envelope is out of sight: a taken debt keeps it for the way back. */
    fun takeOffCategory(id: CategoryId) = change { if (it.categoryId == id) it.copy(categoryId = null) else it }

    fun setComment(text: String) = change { it.copy(comment = text.ifEmpty { null }) }

    fun setDate(date: LocalDate) = change { if (it.date == date) it else it.copy(date = date) }

    fun onKey(key: KeypadKey) = change { old ->
        val edit = old.amount.edit(key, minorDigits(old), old.caret.positionIn(AmountSlot.From, old.amount))
        old.copy(amount = edit.amount, caret = edit.caret?.let { AmountCaret(AmountSlot.From, edit.amount, it) })
    }

    /** Ctrl/Cmd+V into the amount; a text that is not an amount changes nothing. */
    fun paste(text: String) = change { old ->
        val currency = data.value?.accounts?.firstOrNull { it.id == old.accountId }?.currency ?: CurrencyCode("XXX")
        val edit = old.amount.pasted(text, minorDigits(old), currency, old.caret.positionIn(AmountSlot.From, old.amount))
            ?: return@change old
        old.copy(amount = edit.amount, caret = edit.caret?.let { AmountCaret(AmountSlot.From, edit.amount, it) })
    }

    fun clearAmount() = change { it.copy(amount = it.amount.cleared(), caret = null, carry = MoneyCarry()) }

    fun openKeypad() {
        keypad.value = true
        change { it.copy(caret = null) }
    }

    /** A tap at [position] of the amount [value] shown in the field. */
    fun placeCaret(value: String, position: Int) {
        keypad.value = true
        change { it.copy(caret = it.amount.caretAt(AmountSlot.From, value, position)) }
    }

    fun closeKeypad() {
        keypad.value = false
    }

    fun save() {
        val current = draft.value ?: return
        val loaded = data.value ?: return
        val day = today.value ?: return
        if (busy) return
        if (current.carry.recount != null) {
            viewModelScope.launch { messageChannel.send(RATE_SEARCH_MESSAGE) }
            return
        }
        val error = current.validate(loaded.accounts)
        if (error != null) {
            viewModelScope.launch { messageChannel.send(error.text) }
            return
        }
        val postedOn = loaded.operations.firstOrNull { it.id == editId }?.postedOn
        val way = SaveWay.of(current.date, day, editing = editId != null, posting = rule.takeIf { post != null }, postedOn)
        way.refusal?.let { text ->
            viewModelScope.launch { messageChannel.send(text) }
            return
        }
        busy = true
        viewModelScope.launch {
            try {
                val person = current.personId ?: resolvePerson(requireNotNull(current.newPersonName))
                val input = current.toInput(loaded.accounts, person, current.iReturn)
                when (way) {
                    SaveWay.Create -> operations.create(input)
                    SaveWay.Plan -> recurring.create(OneTimePlan.input(input))
                    SaveWay.Update -> operations.update(requireNotNull(editId), input)
                    SaveWay.Replan -> recurring.plan(requireNotNull(editId), input)
                    SaveWay.Post -> requireNotNull(post).let {
                        recurring.post(it.recurringId, it.occurrenceDate, input, ruleUpdate(input))
                    }
                    SaveWay.Reschedule -> recurring.update(requireNotNull(post).recurringId, OneTimePlan.input(input))
                    SaveWay.FuturePostRefused, SaveWay.FutureMoveRefused -> Unit
                }
                closedChannel.send(Unit)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                // Anything, not only [DomainException]: the editor must not stay busy for good.
                if (error is DomainException.Conflict && post != null) {
                    messageChannel.send(ALREADY_POSTED_MESSAGE)
                    closedChannel.send(Unit)
                    return@launch
                }
                busy = false
                if (error is DomainException.TagGone) dropGoneTags()
                messageChannel.send(if (error is DomainException) saveErrorText(error) else SAVE_FAILED_MESSAGE)
            }
        }
    }

    fun delete() {
        val id = editId ?: return
        if (busy) return
        busy = true
        deletion.delete(id)
        viewModelScope.launch { closedChannel.send(Unit) }
    }

    /** The rule with the typed amount, only while the switch is on and the amount really differs from the rule's. */
    private suspend fun ruleUpdate(input: OperationInput): RecurringOperationInput? {
        val posted = rule?.takeUnless { it.isOneTime } ?: return null
        if (!rememberAmount.value) return null
        if (!debtAmountDiffers(posted, (input.details as OperationDetails.Debt).amountMinor)) return null
        val now = recurring.observeRecurringOperation(posted.id).first() ?: return null
        // The rule may have been moved to an account of another currency meanwhile.
        fun currencyOf(details: OperationDetails) = data.value?.accounts?.firstOrNull { it.id == details.primaryAccountId() }?.currency
        if (currencyOf(now.details) != currencyOf(input.details)) return null
        return now.toInput().let { it.copy(details = it.details.withAmountsOf(input.details)) }
    }

    private suspend fun resolvePerson(name: String): PayeeId = payees.findByName(name) ?: payees.create(name)

    /** The tags are not shown here: they are those of the operation. */
    private suspend fun dropGoneTags() {
        val live = editId?.let { operations.observeOperation(it).first() }?.tagIds.orEmpty()
        draft.update { it?.copy(tagIds = live) }
    }

    private fun saveErrorText(error: DomainException): String = when (error) {
        is DomainException.PayeeGone -> PERSON_GONE
        is DomainException.TagGone -> TAG_DROPPED
        is DomainException.NotFound -> "${goneText(error) ?: "Счёт или категория были удалены"} — выберите заново"
        is DomainException.InvalidInput -> "Проверьте данные долга"
        is DomainException.Conflict -> SAVE_FAILED_MESSAGE
    }

    private fun minorDigits(current: DebtDraft): Int =
        data.value?.accounts?.firstOrNull { it.id == current.accountId }?.let { CurrencyMinorUnits.of(it.currency) } ?: 2

    private fun change(transform: (DebtDraft) -> DebtDraft) {
        draft.update { old ->
            if (old == null) return@update null
            val next = transform(old)
            // Typed over: the amount from before the change of account no longer comes back.
            if (next.accountId == old.accountId && next.amount != old.amount) next.copy(carry = MoneyCarry()) else next
        }
    }
}

internal const val PERSON_GONE = "Человек удалён или объединён с другим — выберите заново"
