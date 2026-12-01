package app.moneytracker.feature.operations.entry

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.core.designsystem.component.KeypadKey
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.CurrencyMinorUnits
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.rates.Conversion
import app.moneytracker.core.rates.RateConverter
import app.moneytracker.core.rates.RatesCalendar
import app.moneytracker.feature.operations.deletion.OperationDeletion
import app.moneytracker.feature.operations.entry.logic.AmountResult
import app.moneytracker.feature.operations.entry.logic.AmountSlot
import app.moneytracker.feature.operations.entry.logic.CategoryMode
import app.moneytracker.feature.operations.entry.logic.CategoryRule
import app.moneytracker.feature.operations.entry.logic.EntryDefaults
import app.moneytracker.feature.operations.entry.logic.EntryDraft
import app.moneytracker.feature.operations.entry.logic.EntryKind
import app.moneytracker.feature.operations.entry.logic.EntryResult
import app.moneytracker.feature.operations.picker.PayeePick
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
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.time.Clock

private const val STOP_TIMEOUT_MILLIS = 5_000L

/** Quick entry, editing and deleting of one operation; [operationId] is `null` for a new one. */
internal class EntryViewModel(
    private val operationId: OperationId?,
    private val operations: OperationRepository,
    accounts: AccountRepository,
    categories: CategoryRepository,
    payees: PayeeRepository,
    tags: TagRepository,
    private val rateConverter: RateConverter,
    private val clock: Clock,
    private val deletion: OperationDeletion,
) : ViewModel() {

    private sealed interface Load {
        data object Loading : Load
        data object Ready : Load
        data object NotFound : Load
        data object Unsupported : Load
    }

    private data class ConversionKey(val amount: Money, val target: CurrencyCode, val date: LocalDate)

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    private val closedChannel = Channel<Unit>(Channel.BUFFERED)
    private val load = MutableStateFlow<Load>(Load.Loading)
    private val draft = MutableStateFlow<EntryDraft?>(null)
    private val keypad = MutableStateFlow(operationId == null)
    private var busy = false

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

    val state: StateFlow<EntryUiState> = combine(load, draft, data, dayConverted, keypad) { loadState, current, loaded, converted, keypadVisible ->
        when (loadState) {
            Load.Loading -> EntryUiState.Loading
            Load.NotFound -> EntryUiState.NotFound
            Load.Unsupported -> EntryUiState.Unsupported
            Load.Ready ->
                if (current == null || loaded == null) {
                    EntryUiState.Loading
                } else {
                    EntryUiMapper.ready(current, loaded, operationId != null, converted, today(), keypadVisible)
                }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), EntryUiState.Loading)

    val messages: Flow<String> = messageChannel.receiveAsFlow()

    /** The screen is done (saved or deleted) and goes back. */
    val closed: Flow<Unit> = closedChannel.receiveAsFlow()

    init {
        viewModelScope.launch { initialize() }
    }

    private suspend fun initialize() {
        val loaded = data.filterNotNull().first()
        if (operationId == null) {
            val account = EntryDefaults.defaultAccount(loaded.accounts, loaded.operations)
            val category = EntryDefaults.defaultCategory(loaded.categories, loaded.operations, CategoryMode.Expense)
            draft.value = EntryDraft.empty(today(), account?.id, category)
            load.value = Load.Ready
            return
        }
        val operation = operations.observeOperation(operationId).first()
        if (operation == null) {
            load.value = Load.NotFound
            return
        }
        val existing = EntryDraft.fromOperation(operation, loaded.accounts)
        if (existing == null) {
            load.value = Load.Unsupported
        } else {
            draft.value = existing
            load.value = Load.Ready
        }
    }

    fun setKind(kind: EntryKind) = change { old, loaded ->
        if (old.kind == kind) return@change old
        var next = old.copy(kind = kind, focusedField = AmountSlot.From)
        val from = loaded.accounts.firstOrNull { it.id == old.accountId }
        if (kind == EntryKind.Transfer && from != null && (old.toAccountId == null || old.toAccountId == from.id)) {
            next = next.copy(toAccountId = EntryDefaults.defaultTransferTarget(from, loaded.accounts, loaded.operations)?.id)
        }
        next.fitted(loaded).reconciled(old, loaded)
    }

    fun onKey(key: KeypadKey) = change { old, loaded ->
        val slot = effectiveSlot(old, loaded)
        val digits = minorDigits(old, loaded, slot)
        if (slot == AmountSlot.From) old.copy(amount = old.amount.apply(key, digits)) else old.copy(toAmount = old.toAmount.apply(key, digits))
    }

    fun clearAmount() = change { old, loaded ->
        if (effectiveSlot(old, loaded) == AmountSlot.From) old.copy(amount = old.amount.cleared()) else old.copy(toAmount = old.toAmount.cleared())
    }

    fun openKeypad() {
        keypad.value = true
    }

    fun closeKeypad() {
        keypad.value = false
    }

    fun focus(slot: AmountSlot) {
        keypad.value = true
        change { old, _ -> old.copy(focusedField = slot) }
    }

    fun selectAccount(id: AccountId) = change { old, loaded ->
        if (old.accountId == id) return@change old
        var next = old.copy(accountId = id)
        val from = loaded.accounts.firstOrNull { it.id == id }
        if (old.kind == EntryKind.Transfer && from != null && old.toAccountId == id) {
            next = next.copy(toAccountId = EntryDefaults.defaultTransferTarget(from, loaded.accounts, loaded.operations)?.id)
        }
        next.fitted(loaded).reconciled(old, loaded)
    }

    fun selectToAccount(id: AccountId) = change { old, loaded ->
        if (old.toAccountId == id || old.accountId == id) old else old.copy(toAccountId = id).fitted(loaded).reconciled(old, loaded)
    }

    fun swapAccounts() = change { old, loaded ->
        val swapped = old.copy(accountId = old.toAccountId, toAccountId = old.accountId)
        val withAmounts = if (isFx(old, loaded)) swapped.copy(amount = old.toAmount, toAmount = old.amount) else swapped
        withAmounts.fitted(loaded).reconciled(old, loaded)
    }

    fun selectCategory(id: CategoryId?) = change { old, _ -> old.copy(categoryId = id, categoryTouched = true) }

    fun applyPayee(pick: PayeePick) = change { old, loaded ->
        val withPayee = old.copy(payeeId = pick.id)
        val category = pick.categoryId?.let { id -> loaded.categories.firstOrNull { it.id == id } }
        val mode = modeOf(old, loaded)
        if (category != null && CategoryRule.allows(mode, category)) withPayee.copy(categoryId = category.id, categoryTouched = true) else withPayee
    }

    fun clearPayee() = change { old, _ -> old.copy(payeeId = null) }

    fun setTags(tagIds: Set<TagId>) = change { old, _ -> old.copy(tagIds = tagIds) }

    fun setComment(comment: String) = change { old, _ -> old.copy(comment = comment) }

    fun setDate(date: LocalDate) = change { old, _ -> old.copy(date = date) }

    fun save() {
        val current = draft.value ?: return
        val loaded = data.value ?: return
        if (busy) return
        when (val result = current.toInput(loaded.accounts, isEdit = operationId != null)) {
            is EntryResult.Invalid -> viewModelScope.launch { messageChannel.send(result.error.text) }
            is EntryResult.Valid -> run(failure = ::saveErrorText) {
                if (operationId == null) operations.create(result.input) else operations.update(operationId, result.input)
            }
        }
    }

    fun delete() {
        val id = operationId ?: return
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
            } catch (error: DomainException) {
                busy = false
                messageChannel.send(failure(error))
            }
        }
    }

    private fun saveErrorText(error: DomainException): String = when (error) {
        is DomainException.NotFound -> "Счёт, категория или метка были удалены — выберите заново"
        is DomainException.InvalidInput -> "Проверьте суммы перевода"
        is DomainException.Conflict -> "Не удалось сохранить операцию"
    }

    private fun change(transform: (EntryDraft, EntryData) -> EntryDraft) {
        val loaded = data.value ?: return
        draft.update { old -> if (old == null) null else transform(old, loaded) }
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

    private fun effectiveSlot(current: EntryDraft, loaded: EntryData): AmountSlot =
        if (isFx(current, loaded)) current.focusedField else AmountSlot.From

    private fun minorDigits(current: EntryDraft, loaded: EntryData, slot: AmountSlot): Int {
        val account = accountOf(if (slot == AmountSlot.From) current.accountId else current.toAccountId, loaded)
        return account?.let { CurrencyMinorUnits.of(it.currency) } ?: 2
    }

    /** Trims the typed amounts to the fraction digits of the chosen accounts, so the screen shows what is stored. */
    private fun EntryDraft.fitted(loaded: EntryData): EntryDraft = copy(
        amount = amount.truncated(accountOf(accountId, loaded)?.let { CurrencyMinorUnits.of(it.currency) } ?: 2),
        toAmount = toAmount.truncated(accountOf(toAccountId, loaded)?.let { CurrencyMinorUnits.of(it.currency) } ?: 2),
    )

    /** A default category of the new mode when a change of kind or accounts switched the mode. */
    private fun EntryDraft.reconciled(old: EntryDraft, loaded: EntryData): EntryDraft {
        val newMode = modeOf(this, loaded)
        if (modeOf(old, loaded) == newMode) return this
        return copy(
            categoryId = EntryDefaults.defaultCategory(loaded.categories, loaded.operations, newMode),
            categoryTouched = false,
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
