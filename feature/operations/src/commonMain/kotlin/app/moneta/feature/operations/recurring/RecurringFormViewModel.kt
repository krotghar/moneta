package app.moneta.feature.operations.recurring

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.plan.LoanSchedule
import app.moneta.core.model.account.plan.loanPrincipalMinor
import app.moneta.core.model.account.plan.nextIndex
import app.moneta.core.model.account.plan.schedule
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.DefaultAccountPreference
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.feature.operations.entry.logic.AmountCaret
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.positionIn
import app.moneta.core.model.account.DefaultAccount
import app.moneta.feature.operations.picker.PayeePick
import app.moneta.feature.operations.recurring.logic.RecurringFormState
import app.moneta.feature.operations.recurring.logic.RecurringListMapper
import app.moneta.feature.operations.recurring.logic.RecurringRefs
import app.moneta.feature.operations.recurring.logic.RuleEnding
import app.moneta.feature.operations.recurring.logic.RuleKind
import app.moneta.feature.operations.recurring.logic.RuleResult
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid

private const val STOP_TIMEOUT_MILLIS = 5_000L
internal const val NEW_RULE_TITLE = "Новая регулярная"

/** The records the form chooses from. */
internal data class RuleFormData(
    val accounts: List<Account>,
    val categories: List<Category>,
    val payees: List<Payee>,
) {
    val refs: RecurringRefs get() = RecurringRefs(accounts, categories, payees)
}

internal sealed interface RecurringFormUiState {
    data object Loading : RecurringFormUiState

    data object NotFound : RecurringFormUiState

    data class Ready(
        val form: RecurringFormState,
        val data: RuleFormData,
        val isEdit: Boolean,
        val title: String,
        val today: LocalDate,
        val keypadVisible: Boolean,
    ) : RecurringFormUiState
}

/**
 * The form of a recurring rule: a new one, an existing one ([RecurringFormRoute.recurringId]) or one prefilled from an
 * operation ([RecurringFormRoute.fromOperationId], «Сделать регулярной»).
 */
internal class RecurringFormViewModel(
    private val route: RecurringFormRoute,
    private val recurring: RecurringOperationRepository,
    accounts: AccountRepository,
    categories: CategoryRepository,
    payees: PayeeRepository,
    private val operations: OperationRepository,
    private val todaySource: TodaySource,
    private val defaultAccount: DefaultAccountPreference = DefaultAccountPreference.None,
) : ViewModel() {

    private sealed interface Load {
        data object Loading : Load
        data object NotFound : Load
        data class Ready(val isEdit: Boolean, val title: String, val today: LocalDate) : Load
    }

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    private val closedChannel = Channel<Unit>(Channel.BUFFERED)
    private val load = MutableStateFlow<Load>(Load.Loading)
    private val form = MutableStateFlow<RecurringFormState?>(null)
    private val keypad = MutableStateFlow(false)
    private var original: RecurringOperation? = null
    private var busy = false

    private val data: StateFlow<RuleFormData?> = combine(
        accounts.observeAccounts(includeArchived = true),
        categories.observeCategories(includeArchived = true),
        payees.observePayees(),
        ::RuleFormData,
    ).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val state: StateFlow<RecurringFormUiState> = combine(load, form, data, keypad) { loadState, current, loaded, keypadVisible ->
        when (loadState) {
            Load.Loading -> RecurringFormUiState.Loading
            Load.NotFound -> RecurringFormUiState.NotFound
            is Load.Ready ->
                if (current == null || loaded == null) {
                    RecurringFormUiState.Loading
                } else {
                    RecurringFormUiState.Ready(current, loaded, loadState.isEdit, loadState.title, loadState.today, keypadVisible)
                }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), RecurringFormUiState.Loading)

    val messages: Flow<String> = messageChannel.receiveAsFlow()

    /** The screen is done (saved or deleted) and goes back. */
    val closed: Flow<Unit> = closedChannel.receiveAsFlow()

    init {
        viewModelScope.launch { initialize() }
    }

    private suspend fun initialize() {
        val loaded = data.filterNotNull().first()
        val today = todaySource.observeToday().first()
        val recurringId = route.recurringId?.let(::parseUuid)?.let(::RecurringOperationId)
        if (route.recurringId != null) {
            val rule = recurringId?.let { recurring.observeRecurringOperation(it).first() }
            if (rule == null || rule.meta.deletedAt != null) {
                load.value = Load.NotFound
                return
            }
            original = rule
            form.value = RecurringFormState.fromRule(rule, loaded.accounts)
            load.value = Load.Ready(true, RecurringListMapper.title(rule, loaded.refs), today)
            return
        }
        val loanForm = route.loanAccountId?.let { loanForm(it, loaded.accounts, today) }
        if (loanForm != null) {
            form.value = loanForm
            load.value = Load.Ready(false, NEW_RULE_TITLE, today)
            return
        }
        val operation = route.fromOperationId?.let(::parseUuid)?.let { operations.observeOperation(OperationId(it)).first() }
        if (operation != null) {
            val unit = route.unit?.let { name -> PeriodUnit.entries.firstOrNull { it.name == name } } ?: PeriodUnit.MONTH
            form.value = RecurringFormState.fromOperation(operation, unit, route.step ?: 1, today, loaded.accounts)
            load.value = Load.Ready(false, NEW_RULE_TITLE, today)
            return
        }
        val account = startAccount(loaded.accounts, today)
        form.value = RecurringFormState.new(today, account?.id)
        keypad.value = true
        load.value = Load.Ready(false, NEW_RULE_TITLE, today)
    }

    private suspend fun startAccount(accounts: List<Account>, today: LocalDate): Account? =
        DefaultAccount.of(accounts, defaultAccount.observe().first(), operations.observeOperations().first(), today)

    private suspend fun loanForm(loanAccountId: String, accounts: List<Account>, today: LocalDate): RecurringFormState? {
        val loan = parseUuid(loanAccountId)?.let { id -> accounts.firstOrNull { it.id.value == id } } ?: return null
        val terms = loan.loanTerms ?: return null
        val plan = loan.loanPlan ?: loanPrincipalMinor(loan)?.let { LoanPlan(it, LoanPaymentKind.ANNUITY, null) } ?: return null
        val rows = (schedule(terms, plan) as? LoanSchedule.Rows)?.rows ?: return null
        val row = rows.nextIndex(today)?.let(rows::get) ?: return null
        val source = startAccount(accounts.filter { it.inBudget && it.id != loan.id }, today)
        return RecurringFormState.forLoan(loan, source, row.paymentMinor, row.date, terms.startDate.day)
    }

    private fun parseUuid(text: String): Uuid? = try {
        Uuid.parse(text)
    } catch (_: IllegalArgumentException) {
        null
    }

    fun setKind(kind: RuleKind) = change { old, loaded -> old.withKind(kind, loaded.accounts) }

    fun onKey(key: KeypadKey) = change { old, loaded ->
        val slot = effectiveSlot(old, loaded)
        val digits = minorDigits(old, loaded, slot)
        val edit = old.amountOf(slot).edit(key, digits, old.caret.positionIn(slot, old.amountOf(slot)))
        val caret = edit.caret?.let { AmountCaret(slot, edit.amount, it) }
        if (slot == AmountSlot.From) old.copy(amount = edit.amount, caret = caret) else old.copy(toAmount = edit.amount, caret = caret)
    }

    fun clearAmount() = change { old, loaded ->
        if (effectiveSlot(old, loaded) == AmountSlot.From) {
            old.copy(amount = old.amount.cleared(), caret = null)
        } else {
            old.copy(toAmount = old.toAmount.cleared(), caret = null)
        }
    }

    fun focus(slot: AmountSlot) {
        keypad.value = true
        change { old, _ -> old.copy(focused = slot, caret = null) }
    }

    fun openKeypad() {
        keypad.value = true
        form.update { it?.copy(caret = null) }
    }

    /** A tap at [position] of the amount shown in the field of [slot]. */
    fun placeCaret(slot: AmountSlot, position: Int) {
        keypad.value = true
        change { old, _ ->
            val amount = old.amountOf(slot)
            old.copy(focused = slot, caret = amount.caretAt(slot, amount.display, position))
        }
    }

    fun closeKeypad() {
        keypad.value = false
    }

    /** A field of text takes the focus: the system keyboard comes, the keypad of amounts goes. */
    fun onCommentFocus(focused: Boolean) {
        if (focused) keypad.value = false
    }

    fun selectAccount(id: AccountId) = change { old, loaded -> old.withAccount(id, loaded.accounts) }

    fun selectToAccount(id: AccountId) = change { old, loaded -> old.withToAccount(id, loaded.accounts) }

    fun selectCategory(id: CategoryId?) = change { old, _ -> old.copy(categoryId = id) }

    fun applyPayee(pick: PayeePick) = change { old, _ -> old.copy(payeeId = pick.id) }

    fun clearPayee() = change { old, _ -> old.copy(payeeId = null) }

    fun setComment(comment: String) = change { old, _ -> old.withComment(comment) }

    fun setInterval(unit: PeriodUnit) = change { old, _ -> old.withInterval(unit) }

    fun changeStep(delta: Int) = change { old, _ -> old.withStepChange(delta) }

    fun setCalendarMonth(on: Boolean) = change { old, _ -> old.withCalendarMonth(on) }

    fun toggleWeekday(day: kotlinx.datetime.DayOfWeek) = change { old, _ -> old.withWeekdayToggled(day) }

    fun setMonthDay(day: Int) = change { old, _ -> old.withMonthDay(day) }

    fun setStartDate(date: LocalDate) = change { old, _ -> old.withStartDate(date) }

    fun setEnding(ending: RuleEnding) = change { old, _ -> old.withEnding(ending) }

    fun setEndDate(date: LocalDate) = change { old, _ -> old.withEndDate(date) }

    fun changeCount(delta: Int) = change { old, _ -> old.withCountChange(delta) }

    fun save() {
        val current = form.value ?: return
        val loaded = data.value ?: return
        val ready = load.value as? Load.Ready ?: return
        if (busy) return
        busy = true
        viewModelScope.launch {
            val rule = original
            val hasHandled = rule != null && recurring.observeHandled().first().any { it.recurringOperationId == rule.id }
            when (val result = current.toInput(loaded.accounts, rule, hasHandled, ready.today)) {
                is RuleResult.Invalid -> {
                    busy = false
                    messageChannel.send(result.error.text)
                }
                is RuleResult.Valid -> try {
                    if (rule == null) recurring.create(result.input) else recurring.update(rule.id, result.input)
                    closedChannel.send(Unit)
                } catch (error: DomainException) {
                    busy = false
                    messageChannel.send(saveErrorText(error))
                }
            }
        }
    }

    fun delete() {
        val rule = original ?: return
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                recurring.delete(rule.id)
                closedChannel.send(Unit)
            } catch (_: DomainException) {
                busy = false
                messageChannel.send("Не удалось удалить правило")
            }
        }
    }

    private fun saveErrorText(error: DomainException): String = when (error) {
        is DomainException.NotFound -> "Счёт, категория или получатель были удалены — выберите заново"
        is DomainException.InvalidInput -> "Проверьте расписание и суммы"
        is DomainException.Conflict -> "Не удалось сохранить правило"
    }

    private fun change(transform: (RecurringFormState, RuleFormData) -> RecurringFormState) {
        val loaded = data.value ?: return
        form.update { old -> if (old == null) null else transform(old, loaded).fitted(loaded) }
    }

    private fun accountOf(id: AccountId?, loaded: RuleFormData): Account? = loaded.accounts.firstOrNull { it.id == id }

    private fun isFx(current: RecurringFormState, loaded: RuleFormData): Boolean {
        if (current.kind != RuleKind.Transfer) return false
        val from = accountOf(current.accountId, loaded)
        val to = accountOf(current.toAccountId, loaded)
        return from != null && to != null && from.currency != to.currency
    }

    private fun effectiveSlot(current: RecurringFormState, loaded: RuleFormData): AmountSlot =
        if (isFx(current, loaded)) current.focused else AmountSlot.From

    private fun minorDigits(current: RecurringFormState, loaded: RuleFormData, slot: AmountSlot): Int {
        val account = accountOf(if (slot == AmountSlot.From) current.accountId else current.toAccountId, loaded)
        return account?.let { CurrencyMinorUnits.of(it.currency) } ?: 2
    }

    /** Trims the typed amounts to the fraction digits of the chosen accounts, so the screen shows what is stored. */
    private fun RecurringFormState.fitted(loaded: RuleFormData): RecurringFormState = copy(
        amount = amount.truncated(minorDigits(this, loaded, AmountSlot.From)),
        toAmount = toAmount.truncated(minorDigits(this, loaded, AmountSlot.To)),
    )
}
