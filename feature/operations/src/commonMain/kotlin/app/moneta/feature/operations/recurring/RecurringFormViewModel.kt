package app.moneta.feature.operations.recurring

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.component.formatShortDate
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
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.ScheduleChange
import app.moneta.core.model.recurring.firstDates
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.core.rates.AmountPrefill
import app.moneta.core.rates.PrefillDirection
import app.moneta.feature.operations.entry.logic.AccountMoney
import app.moneta.feature.operations.entry.logic.AmountCaret
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.AmountResult
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.EntryError
import app.moneta.feature.operations.entry.logic.MoneyCarry
import app.moneta.feature.operations.entry.logic.RATE_SEARCH_MESSAGE
import app.moneta.feature.operations.entry.logic.RecountRequest
import app.moneta.feature.operations.entry.logic.carriedTo
import app.moneta.feature.operations.entry.logic.recounted
import app.moneta.feature.operations.entry.logic.positionIn
import app.moneta.core.model.account.DefaultAccount
import app.moneta.core.model.operation.OperationDetails
import app.moneta.feature.operations.entry.logic.withHiddenPayeeOf
import app.moneta.feature.operations.picker.PayeePick
import app.moneta.feature.operations.recurring.logic.RecurringFormState
import app.moneta.feature.operations.recurring.logic.RecurringListMapper
import app.moneta.feature.operations.recurring.logic.RecurringRefs
import app.moneta.feature.operations.recurring.logic.mergedInput
import app.moneta.feature.operations.recurring.logic.RuleEnding
import app.moneta.feature.operations.recurring.logic.RuleKind
import app.moneta.feature.operations.recurring.logic.RuleResult
import app.moneta.feature.operations.table.goneText
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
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
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid

private const val STOP_TIMEOUT_MILLIS = 5_000L
private const val NOT_SAVED = "Не удалось сохранить правило"
private const val NOT_DELETED = "Не удалось удалить правило"
private const val DELETED_ELSEWHERE = "Правило уже удалено"
private const val CHANGED_ELSEWHERE = "Правило изменили на другом устройстве — закройте и откройте заново"

/** The records the form chooses from. */
internal data class RuleFormData(
    val accounts: List<Account>,
    val categories: List<Category>,
    val payees: List<Payee>,
) {
    val refs: RecurringRefs get() = RecurringRefs(accounts, categories, payees)
}

/** The fields of the form a failed save can point at; those with a typed text also keep it. */
internal enum class RuleField { Amount, Account, ToAccount, ToAmount, Payee, Comment, Step, StartDate, EndDate, Count }

internal sealed interface RuleOutcome {
    data class Saved(val id: RecurringOperationId) : RuleOutcome
    data class Invalid(val field: RuleField, val text: String) : RuleOutcome
    data class Failed(val text: String) : RuleOutcome
}

/** A text as it stands in its field; [valid] is false while the form holds no value read from it. */
internal data class TypedText(val text: String, val valid: Boolean)

/** The amounts as they stood when their sheet was opened. */
internal data class RuleAmounts(
    val amount: AmountExpression,
    val toAmount: AmountExpression,
    val focused: AmountSlot,
    val caret: AmountCaret?,
    val carry: MoneyCarry,
    val typed: Map<RuleField, TypedText>,
)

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
        /** Something differs from what was opened or saved last. */
        val dirty: Boolean,
        val typed: Map<RuleField, TypedText>,
        /** The first day «Ближайшие» may name. */
        val datesFrom: LocalDate = today,
    ) : RecurringFormUiState {
        /** What the text field [field] shows: the typed text, or the value of the form. */
        fun text(field: RuleField): String = typed[field]?.text ?: when (field) {
            RuleField.Amount -> form.amount.asText()
            RuleField.ToAmount -> form.toAmount.asText()
            RuleField.Payee -> data.payees.firstOrNull { it.id == form.payeeId }?.name.orEmpty()
            RuleField.Comment -> form.comment
            RuleField.Step -> form.shownStep.toString()
            RuleField.Count -> form.count.toString()
            RuleField.StartDate -> formatShortDate(form.startDate)
            RuleField.EndDate -> formatShortDate(form.endDate)
            RuleField.Account, RuleField.ToAccount -> ""
        }

        private fun AmountExpression.asText(): String = if (this == AmountExpression()) "" else display
    }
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
    private val payees: PayeeRepository,
    private val operations: OperationRepository,
    private val todaySource: TodaySource,
    private val edits: RuleEdits,
    private val amountPrefill: AmountPrefill,
    private val defaultAccount: DefaultAccountPreference = DefaultAccountPreference.None,
) : ViewModel() {

    private sealed interface Load {
        data object Loading : Load
        data object NotFound : Load
        data class Ready(val isEdit: Boolean, val title: String, val today: LocalDate, val initial: RecurringFormState) : Load
    }

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    private val closedChannel = Channel<Unit>(Channel.BUFFERED)
    private val load = MutableStateFlow<Load>(Load.Loading)
    private val form = MutableStateFlow<RecurringFormState?>(null)
    private val keypad = MutableStateFlow(false)
    private val typed = MutableStateFlow<Map<RuleField, TypedText>>(emptyMap())
    private var original: RecurringOperation? = null
    private val writing = MutableStateFlow(false)

    /** A save or a deletion is under way, or done: the screen is about to close. */
    val saving: StateFlow<Boolean> = writing

    private var busy: Boolean
        get() = writing.value
        set(value) {
            writing.value = value
        }

    /** The amounts came with the form: on an account of another currency they are counted anew. */
    private var readyMoney = false
    private var following = false

    /** The days of the week were switched by hand: the start no longer moves them. */
    private var weekdaysChosen = false

    /** The day of the month was chosen by hand: a typed start no longer moves it. */
    private var monthDayChosen = false

    /** The rule this form has created, in case it could not be read back. */
    private var createdId: RecurringOperationId? = null

    private val today: StateFlow<LocalDate?> = todaySource.observeToday().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val handled: StateFlow<Set<OccurrenceKey>> = recurring.observeHandled().stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Who waits for the answer of the [submit] under way. */
    private val submitting = mutableListOf<(RuleOutcome) -> Unit>()

    private val data: StateFlow<RuleFormData?> = combine(
        accounts.observeAccounts(includeArchived = true),
        categories.observeCategories(includeArchived = true),
        payees.observePayees(),
        ::RuleFormData,
    ).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val state: StateFlow<RecurringFormUiState> = combine(load, form, combine(data, today, handled, ::Triple), keypad, typed) { loadState, current, (loaded, day, handledDates), keypadVisible, texts ->
        when (loadState) {
            Load.Loading -> RecurringFormUiState.Loading
            Load.NotFound -> RecurringFormUiState.NotFound
            is Load.Ready ->
                if (current == null || loaded == null) {
                    RecurringFormUiState.Loading
                } else {
                    RecurringFormUiState.Ready(
                        current, loaded, loadState.isEdit, loadState.title, day ?: loadState.today, keypadVisible,
                        dirty = isDirty(current, loaded, loadState.initial, texts),
                        typed = texts,
                        datesFrom = datesFrom(current, handledDates, day ?: loadState.today),
                    )
                }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), RecurringFormUiState.Loading)

    val messages: Flow<String> = messageChannel.receiveAsFlow()

    /** The screen is done (saved or deleted) and goes back. */
    val closed: Flow<Unit> = closedChannel.receiveAsFlow()

    init {
        viewModelScope.launch { initialize() }
        trackRecount()
    }

    private fun datesFrom(current: RecurringFormState, handled: Set<OccurrenceKey>, day: LocalDate): LocalDate {
        val rule = original ?: return day
        val schedule = current.rule() ?: return day
        return maxOf(day, ScheduleChange.trackFrom(rule, schedule, handled, day) ?: day)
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
            open(RecurringFormState.fromRule(rule, loaded.accounts), true, RecurringListMapper.title(rule, loaded.refs), today)
            return
        }
        val loanForm = route.loanAccountId?.let { loanForm(it, loaded.accounts, today) }
        if (loanForm != null) {
            open(loanForm, false, NEW_RULE_TITLE, today)
            return
        }
        val operation = route.fromOperationId?.let(::parseUuid)?.let { operations.observeOperation(OperationId(it)).first() }
        if (operation != null) {
            val unit = route.unit?.let { name -> PeriodUnit.entries.firstOrNull { it.name == name } } ?: PeriodUnit.MONTH
            val filled = RecurringFormState.fromOperation(operation, unit, route.step ?: 1, today, loaded.accounts)
            open(filled, false, NEW_RULE_TITLE, today)
            return
        }
        val account = startAccount(loaded.accounts, today)
        keypad.value = true
        open(RecurringFormState.new(today, account?.id), false, NEW_RULE_TITLE, today)
        readyMoney = false
    }

    private fun isDirty(
        current: RecurringFormState,
        loaded: RuleFormData,
        initial: RecurringFormState,
        texts: Map<RuleField, TypedText>,
    ): Boolean = current.meaning() != initial.meaning() ||
        texts.any { (field, text) -> !text.valid && current.shows(field, loaded) } ||
        newPayee(current, texts) != null

    /**
     * For the card, which stays open for days: while nothing is typed, the form follows the stored rule — the family's
     * edit, an undo. With something typed it is left alone, and [submit] lays the changed fields over the fresh rule.
     */
    fun followStored() {
        if (following) return
        following = true
        viewModelScope.launch {
            load.first { it != Load.Loading }
            val id = original?.id ?: return@launch
            combine(recurring.observeRecurringOperation(id), form, typed) { rule, _, _ -> rule }.collect(::follow)
        }
    }

    private fun follow(rule: RecurringOperation?) {
        if (busy || rule == null || rule.meta.deletedAt != null || rule == original) return
        val loaded = data.value ?: return
        val ready = load.value as? Load.Ready ?: return
        val current = form.value ?: return
        // A half-typed text may equal the old value on its way to another one.
        if (typed.value.isNotEmpty() || isDirty(current, loaded, ready.initial, typed.value)) return
        val fresh = RecurringFormState.fromRule(rule, loaded.accounts)
        original = rule
        weekdaysChosen = false
        monthDayChosen = false
        load.value = Load.Ready(true, RecurringListMapper.title(rule, loaded.refs), ready.today, fresh)
        form.value = fresh
    }

    private fun open(opened: RecurringFormState, isEdit: Boolean, title: String, today: LocalDate) {
        form.value = opened
        readyMoney = true
        load.value = Load.Ready(isEdit, title, today, opened)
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

    fun setKind(kind: RuleKind) = change { old, loaded ->
        // Income and expense do not share a payee: what was typed for one does not come to the other.
        if (kind == RuleKind.Income || old.kind == RuleKind.Income) forget(RuleField.Payee)
        old.withKind(kind, loaded.accounts)
    }

    fun onKey(key: KeypadKey) = change { old, loaded ->
        val slot = effectiveSlot(old, loaded)
        forget(slot.field)
        val digits = minorDigits(old, loaded, slot)
        val edit = old.amountOf(slot).edit(key, digits, old.caret.positionIn(slot, old.amountOf(slot)))
        val caret = edit.caret?.let { AmountCaret(slot, edit.amount, it) }
        if (slot == AmountSlot.From) old.copy(amount = edit.amount, caret = caret) else old.copy(toAmount = edit.amount, caret = caret)
    }

    fun clearAmount() = change { old, loaded ->
        forget(effectiveSlot(old, loaded).field)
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

    fun amounts(): RuleAmounts? = form.value?.let { current ->
        RuleAmounts(current.amount, current.toAmount, current.focused, current.caret, current.carry, typed.value.filterKeys { it == RuleField.Amount || it == RuleField.ToAmount })
    }

    /** Past [change]: what was typed since is not a new choice, so the carried amounts stay. */
    fun putBack(kept: RuleAmounts) {
        typed.update { it - RuleField.Amount - RuleField.ToAmount + kept.typed }
        form.update { it?.copy(amount = kept.amount, toAmount = kept.toAmount, focused = kept.focused, caret = kept.caret, carry = kept.carry) }
    }

    /** A field of text takes the focus: the system keyboard comes, the keypad of amounts goes. */
    fun onCommentFocus(focused: Boolean) {
        if (focused) keypad.value = false
    }

    fun selectAccount(id: AccountId) = change { old, loaded -> old.withAccount(id, loaded.accounts).withMoneyCarried(old, loaded) }

    fun selectToAccount(id: AccountId) = change { old, loaded -> old.withToAccount(id, loaded.accounts).withMoneyCarried(old, loaded) }

    private fun RecurringFormState.withMoneyCarried(old: RecurringFormState, loaded: RuleFormData): RecurringFormState {
        if (!readyMoney) return this
        fun currency(id: AccountId?) = accountOf(id, loaded)?.currency
        fun amountOf(slot: AmountSlot) = if (typed.value[slot.field]?.valid == false) AmountExpression() else old.amountOf(slot)
        val transfer = kind == RuleKind.Transfer
        val now = AccountMoney(
            from = currency(old.accountId) ?: return this,
            to = if (transfer) currency(old.toAccountId) ?: return this else null,
            amount = amountOf(AmountSlot.From),
            toAmount = amountOf(AmountSlot.To),
        )
        val from = currency(accountId) ?: return this
        val carried = now.carriedTo(from, if (transfer) currency(toAccountId) else null, old.carry) ?: return this
        forget(RuleField.Amount)
        forget(RuleField.ToAmount)
        return copy(amount = carried.amount, toAmount = carried.toAmount, carry = carried.carry, caret = null)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun trackRecount() {
        viewModelScope.launch {
            combine(form, today) { current, day -> if (day == null) null else current?.recountRequest(day) }.distinctUntilChanged()
                .mapLatest { request -> request?.let { it to amountPrefill.recounted(it) } }
                .collect { result ->
                    val (request, counted) = result ?: return@collect
                    form.update { old ->
                        if (old == null || old.recountRequest(request.date) != request) return@update old
                        val carry = old.carry.copy(recount = null)
                        if (request.recount.slot == AmountSlot.From) old.copy(amount = counted, carry = carry) else old.copy(toAmount = counted, carry = carry)
                    }
                }
        }
    }

    private fun RecurringFormState.recountRequest(day: LocalDate): RecountRequest? {
        val recount = carry.recount ?: return null
        val account = (if (recount.slot == AmountSlot.From) accountId else toAccountId) ?: return null
        val pays = recount.slot == AmountSlot.From && kind != RuleKind.Income
        return RecountRequest(recount, account, day, if (pays) PrefillDirection.EXPENSE else PrefillDirection.INCOME)
    }

    fun selectCategory(id: CategoryId?) = change { old, _ -> old.copy(categoryId = id) }

    fun applyPayee(pick: PayeePick) = change { old, _ ->
        forget(RuleField.Payee)
        old.copy(payeeId = pick.id)
    }

    fun clearPayee() = change { old, _ ->
        forget(RuleField.Payee)
        old.copy(payeeId = null)
    }

    /** The name as typed; one nobody has yet becomes a new payee when the rule is saved. */
    fun setPayeeText(text: String) {
        val loaded = data.value ?: return
        typed.update { it + (RuleField.Payee to TypedText(text, true)) }
        change { old, _ -> old.copy(payeeId = payeeNamed(text, loaded)?.id) }
    }

    private fun payeeNamed(name: String, loaded: RuleFormData): Payee? =
        loaded.payees.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    /** The typed name the form holds no payee for: the family may have added one by now. */
    private fun newPayee(current: RecurringFormState, texts: Map<RuleField, TypedText>): String? {
        if (current.kind != RuleKind.Expense || current.payeeId != null) return null
        return texts[RuleField.Payee]?.text?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun setComment(comment: String) = change { old, _ ->
        typed.update { it + (RuleField.Comment to TypedText(comment, true)) }
        old.withComment(comment)
    }

    fun setInterval(unit: PeriodUnit) = change { old, _ -> old.withInterval(unit).forgettingStep(old) }

    fun changeStep(delta: Int) = change { old, _ ->
        forget(RuleField.Step)
        old.withStepChange(delta)
    }

    fun setCalendarMonth(on: Boolean) = change { old, _ -> old.withCalendarMonth(on).forgettingStep(old) }

    /** Months and days are two different steps: a typed one does not pass for the other. */
    private fun RecurringFormState.forgettingStep(old: RecurringFormState): RecurringFormState {
        if (byDays != old.byDays) forget(RuleField.Step)
        return this
    }

    fun toggleWeekday(day: kotlinx.datetime.DayOfWeek) = change { old, _ ->
        weekdaysChosen = true
        old.withWeekdayToggled(day)
    }

    fun setMonthDay(day: Int) = change { old, _ ->
        monthDayChosen = true
        old.withMonthDay(day)
    }

    fun setStartDate(date: LocalDate) = change { old, _ ->
        forget(RuleField.StartDate)
        old.withStartDate(date)
    }

    fun setEnding(ending: RuleEnding) = change { old, _ -> old.withEnding(ending) }

    fun setEndDate(date: LocalDate) = change { old, _ ->
        forget(RuleField.EndDate)
        old.withEndDate(date)
    }

    fun changeCount(delta: Int) = change { old, _ ->
        forget(RuleField.Count)
        old.withCountChange(delta)
    }

    fun setAmountText(slot: AmountSlot, text: String) {
        val current = form.value ?: return
        val loaded = data.value ?: return
        val valid = readAmount(current, loaded, slot, text) != null
        typed.update { it + (slot.field to TypedText(text, valid)) }
        change { old, _ -> old.copy(caret = null, carry = MoneyCarry()) }
    }

    fun setStepText(text: String) = setNumberText(RuleField.Step, text, 1..RecurringFormState.MAX_STEP) { old, step ->
        if (old.byDays) old.copy(dayStep = step) else old.copy(step = step)
    }

    fun setCountText(text: String) = setNumberText(RuleField.Count, text, RecurringFormState.MIN_COUNT..RecurringFormState.MAX_COUNT) { old, count ->
        old.copy(count = count)
    }

    /** [date] is what the field read from [text]; `null` — nothing it accepts. */
    fun setStartDateText(text: String, date: LocalDate?) {
        val initial = (load.value as? Load.Ready)?.initial ?: return
        typed.update { it + (RuleField.StartDate to TypedText(text, date != null)) }
        if (date == null) return
        // What follows the start is decided by the form as it was opened: a half-typed date must leave no trace.
        val opened = initial.withStartDate(date)
        change { old, _ ->
            old.copy(
                startDate = date,
                monthDay = if (monthDayChosen) old.monthDay else opened.monthDay,
                weekdays = if (weekdaysChosen) old.weekdays else opened.weekdays,
                endDate = if (RuleField.EndDate in typed.value) old.endDate else opened.endDate,
            )
        }
    }

    /** An end before the start stays as typed: [submit] answers it. */
    fun setEndDateText(text: String, date: LocalDate?) {
        typed.update { it + (RuleField.EndDate to TypedText(text, date != null)) }
        if (date != null) change { old, _ -> old.copy(endDate = date) }
    }

    private fun setNumberText(field: RuleField, text: String, range: IntRange, apply: (RecurringFormState, Int) -> RecurringFormState) {
        val number = text.trim().toIntOrNull()?.takeIf { it in range }
        typed.update { it + (field to TypedText(text, number != null)) }
        if (number != null) change { old, _ -> apply(old, number) }
    }

    /** «Не сохранять»: back to what was opened. */
    fun discard() {
        typed.value = emptyMap()
        form.value = (load.value as? Load.Ready)?.initial ?: return
    }

    private fun forget(field: RuleField) {
        typed.update { it - field }
    }

    /** The phone's «Сохранить»: a failure goes to [messages], success to [closed]. */
    fun save() {
        write(checkDates = false) { outcome, _ ->
            when (outcome) {
                is RuleOutcome.Saved -> closedChannel.trySend(Unit)
                is RuleOutcome.Invalid -> messageChannel.trySend(outcome.text)
                is RuleOutcome.Failed -> messageChannel.trySend(outcome.text)
            }
        }
    }

    /**
     * The card's «Сохранить»: the form stays open on the saved rule. Every call gets one answer; a call made while the
     * rule is being written gets the answer of that write.
     */
    fun submit(onResult: (RuleOutcome) -> Unit) {
        if (submitting.isNotEmpty()) {
            submitting += onResult
            return
        }
        submitting += onResult
        val started = write(checkDates = true) { outcome, written ->
            // The rule is written: what fails from here on does not take the answer back.
            if (written != null) {
                attempt { record(written) }
                attempt { rebase(written) }
                busy = false
            }
            val waiting = submitting.toList()
            submitting.clear()
            waiting.forEach { it(outcome) }
        }
        if (!started) {
            submitting.clear()
            onResult(RuleOutcome.Failed(NOT_SAVED))
        }
    }

    /** `Throwable`: a failure of the database in the browser is not an `Exception`. */
    private suspend fun attempt(block: suspend () -> Unit) {
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
        }
    }

    private class Refused(val text: String) : Exception()

    /** What a successful write was made of. */
    private class Written(
        val id: RecurringOperationId,
        val before: RecurringOperation?,
        val form: RecurringFormState,
        val texts: Map<RuleField, TypedText>,
        val kept: List<LocalDate>,
    )

    /** `false` — there is nothing to write yet, or another write is under way. */
    private fun write(checkDates: Boolean, onDone: suspend (RuleOutcome, Written?) -> Unit): Boolean {
        var current = form.value ?: return false
        val loaded = data.value ?: return false
        val ready = load.value as? Load.Ready ?: return false
        val texts = typed.value
        if (busy) return false
        busy = true
        viewModelScope.launch {
            var written: Written? = null
            val outcome = try {
                // As it is now: a schedule the family changed meanwhile keeps its waiting payments.
                val rule = (original?.id ?: createdId)?.let { recurring.observeRecurringOperation(it).first() } ?: original
                // A form stays open for days: it writes with the day of the write.
                val day = todaySource.observeToday().first()
                val handled = recurring.observeHandled().first()
                var result = current.toInput(loaded.accounts, rule, handled, day)
                check(current, loaded, texts, result, checkDates) ?: run {
                    // The card lays the edit over the rule as it is now; the phone writes its form whole.
                    val merging = checkDates && rule != null
                    val before = if (merging) recurring.observeRecurringOperation(rule.id).first() else null
                    val name = newPayee(current, texts)
                    // Asked before the payee is created: a refused save leaves nothing behind.
                    if (merging) {
                        if (before == null || before.meta.deletedAt != null) throw Refused(DELETED_ELSEWHERE)
                        mergedInput(current, ready.initial, before, loaded.accounts, handled, day)
                    }
                    if (name != null) {
                        val id = payees.findByName(name) ?: payees.create(name)
                        current = current.copy(payeeId = id)
                        form.update { it?.copy(payeeId = id) }
                    }
                    if (merging) {
                        result = mergedInput(current, ready.initial, requireNotNull(before), loaded.accounts, handled, day)
                    } else if (name != null) {
                        result = current.toInput(loaded.accounts, rule, handled, day)
                    }
                    when (val outcomeOfForm = result) {
                        is RuleResult.Invalid -> RuleOutcome.Invalid(fieldOf(outcomeOfForm.error, current, loaded), outcomeOfForm.error.text)
                        is RuleResult.Valid -> {
                            val input = outcomeOfForm.input.let { it.copy(details = it.details.withHiddenPayeeOf(storedDetails(rule))) }
                            val now = before ?: rule
                            val kept = now?.let { ScheduleChange.waiting(it, input.rule, handled, day) }.orEmpty()
                            val id = if (rule == null) recurring.create(input) else rule.id.also { recurring.update(it, input, keepWaiting = kept) }
                            if (rule == null) createdId = id
                            written = Written(id, before, current, texts, kept)
                            RuleOutcome.Saved(id)
                        }
                    }
                }
            } catch (error: Refused) {
                RuleOutcome.Failed(error.text)
            } catch (error: DomainException.Conflict) {
                RuleOutcome.Failed(if (checkDates) CHANGED_ELSEWHERE else saveErrorText(error))
            } catch (error: DomainException.PayeeGone) {
                RuleOutcome.Invalid(RuleField.Payee, saveErrorText(error))
            } catch (error: DomainException) {
                RuleOutcome.Failed(saveErrorText(error))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                RuleOutcome.Failed(NOT_SAVED)
            }
            if (outcome !is RuleOutcome.Saved) busy = false
            onDone(outcome, written)
        }
        return true
    }

    /** What keeps the form from being saved, in the order of its fields. */
    private fun check(
        current: RecurringFormState,
        loaded: RuleFormData,
        texts: Map<RuleField, TypedText>,
        result: RuleResult,
        checkDates: Boolean,
    ): RuleOutcome.Invalid? {
        fun unread(field: RuleField): Boolean {
            val text = texts[field] ?: return false
            if (!current.shows(field, loaded)) return false
            return when (field) {
                RuleField.Amount -> readAmount(current, loaded, AmountSlot.From, text.text) == null
                RuleField.ToAmount -> readAmount(current, loaded, AmountSlot.To, text.text) == null
                else -> !text.valid
            }
        }
        current.carry.recount?.let { return RuleOutcome.Invalid(it.slot.field, RATE_SEARCH_MESSAGE) }
        if (unread(RuleField.Amount)) return RuleOutcome.Invalid(RuleField.Amount, EntryError.NoAmount.text)
        if (unread(RuleField.ToAmount)) return RuleOutcome.Invalid(RuleField.ToAmount, EntryError.NoToAmount.text)
        val rule = current.rule()
        // [toInput] calls a schedule it cannot build a wrong amount; the dates below name it better.
        if (result is RuleResult.Invalid && !(checkDates && rule == null && result.error == EntryError.NotPositive)) {
            return RuleOutcome.Invalid(fieldOf(result.error, current, loaded), result.error.text)
        }
        if (unread(RuleField.Step)) return RuleOutcome.Invalid(RuleField.Step, "Интервал — от 1")
        for (field in listOf(RuleField.StartDate, RuleField.EndDate)) {
            if (unread(field)) {
                val blank = texts.getValue(field).text.isBlank()
                return RuleOutcome.Invalid(field, if (blank) "Укажите дату" else "Не похоже на дату, например 24.12")
            }
        }
        if (unread(RuleField.Count)) return RuleOutcome.Invalid(RuleField.Count, "Сколько раз — от 2")
        if (checkDates && (rule == null || rule.firstDates(rule.startDate, 1).isEmpty())) {
            val field = if (current.ending == RuleEnding.Date) RuleField.EndDate else RuleField.StartDate
            return RuleOutcome.Invalid(field, "По этим условиям нет ни одной даты")
        }
        return null
    }

    private fun fieldOf(error: EntryError, current: RecurringFormState, loaded: RuleFormData): RuleField = when (error) {
        EntryError.NoAccount, EntryError.AccountGone -> if (accountOf(current.accountId, loaded) == null) RuleField.Account else RuleField.ToAccount
        EntryError.SameAccount -> RuleField.ToAccount
        EntryError.NoToAmount -> RuleField.ToAmount
        EntryError.NoAmount, EntryError.NotPositive, EntryError.TooLarge, EntryError.NoAccountAmount -> {
            val from = current.amount.evaluate(minorDigits(current, loaded, AmountSlot.From))
            if (from is AmountResult.Value) RuleField.ToAmount else RuleField.Amount
        }
    }

    private suspend fun record(written: Written) {
        val before = written.before
        if (before == null) {
            edits.created(written.id)
        } else {
            recurring.observeRecurringOperation(written.id).first()?.let { edits.changed(before, it, written.kept) }
        }
    }

    /** The saved rule becomes the one the form edits, what was written — its initial value. */
    private suspend fun rebase(written: Written) {
        val rule = recurring.observeRecurringOperation(written.id).first() ?: return
        val loaded = data.value ?: return
        val ready = load.value as? Load.Ready ?: return
        original = rule
        readyMoney = true
        // The form follows the rule, which may hold what the family changed; unless it was typed in during the write.
        var initial = written.form
        if (typed.value == written.texts && form.value?.meaning() == written.form.meaning()) {
            initial = RecurringFormState.fromRule(rule, loaded.accounts)
            weekdaysChosen = false
            monthDayChosen = false
            typed.value = emptyMap()
            form.value = initial
        }
        load.value = Load.Ready(true, RecurringListMapper.title(rule, loaded.refs), ready.today, initial)
        keypad.value = false
    }

    /** «Удалить правило»: without a question, taken back by «Вернуть». [onResult] gets `null` or why it failed. */
    fun remove(onResult: (String?) -> Unit) {
        val rule = original ?: return onResult(NOT_DELETED)
        if (busy) return onResult(NOT_DELETED)
        busy = true
        // Closing the card must not leave a deleted rule without its step of undo.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                var deleted = false
                attempt {
                    recurring.delete(rule.id)
                    deleted = true
                }
                if (deleted) {
                    attempt { edits.deleted(rule.id) }
                } else {
                    busy = false
                }
                onResult(if (deleted) null else NOT_DELETED)
            }
        }
    }

    /** The phone's «Удалить правило»: a failure goes to [messages], success to [closed]. */
    fun delete() {
        if (original == null || busy) return
        remove { error -> if (error == null) closedChannel.trySend(Unit) else messageChannel.trySend(error) }
    }

    /** What the form was opened on, as it is now. */
    private suspend fun storedDetails(rule: RecurringOperation?): OperationDetails? = if (rule != null) {
        recurring.observeRecurringOperation(rule.id).first()?.details
    } else {
        route.fromOperationId?.let(::parseUuid)?.let { operations.observeOperation(OperationId(it)).first() }?.details
    }

    private fun saveErrorText(error: DomainException): String = when (error) {
        is DomainException.NotFound -> "${goneText(error) ?: "Счёт или категория были удалены"} — выберите заново"
        is DomainException.InvalidInput -> "Проверьте расписание и суммы"
        is DomainException.Conflict -> NOT_SAVED
    }

    private fun change(transform: (RecurringFormState, RuleFormData) -> RecurringFormState) {
        val loaded = data.value ?: return
        form.update { old -> if (old == null) null else transform(old, loaded).withTypedAmounts(loaded).fitted(loaded).forgettingBefore(old) }
    }

    /** Typed over: the amounts from before the change of accounts no longer come back. */
    private fun RecurringFormState.forgettingBefore(old: RecurringFormState): RecurringFormState {
        val sameAccounts = accountId == old.accountId && toAccountId == old.toAccountId
        return if (sameAccounts && (amount != old.amount || toAmount != old.toAmount)) copy(carry = MoneyCarry()) else this
    }

    /** A typed amount is read again: another account may take other fraction digits. */
    private fun RecurringFormState.withTypedAmounts(loaded: RuleFormData): RecurringFormState {
        val from = typed.value[RuleField.Amount]?.let { readAmount(this, loaded, AmountSlot.From, it.text) }
        val to = typed.value[RuleField.ToAmount]?.let { readAmount(this, loaded, AmountSlot.To, it.text) }
        return copy(amount = from ?: amount, toAmount = to ?: toAmount)
    }

    private fun readAmount(current: RecurringFormState, loaded: RuleFormData, slot: AmountSlot, text: String): AmountExpression? {
        val account = accountOf(if (slot == AmountSlot.From) current.accountId else current.toAccountId, loaded)
        return AmountExpression.parse(text, minorDigits(current, loaded, slot), account?.currency ?: CurrencyCode("XXX"))
    }

    private val AmountSlot.field: RuleField get() = if (this == AmountSlot.From) RuleField.Amount else RuleField.ToAmount

    /** The form without what only tells where the keypad types. */
    private fun RecurringFormState.meaning(): RecurringFormState = copy(
        focused = AmountSlot.From,
        caret = null,
        carry = MoneyCarry(),
        toAccountId = toAccountId.takeIf { kind == RuleKind.Transfer },
        toAmount = if (kind == RuleKind.Transfer) toAmount else AmountExpression(),
    )

    /** Whether the field takes part in the rule as it is set now. */
    private fun RecurringFormState.shows(field: RuleField, loaded: RuleFormData): Boolean = when (field) {
        RuleField.ToAmount -> isFx(this, loaded)
        RuleField.EndDate -> ending == RuleEnding.Date
        RuleField.Count -> ending == RuleEnding.Count
        RuleField.Payee -> kind == RuleKind.Expense
        RuleField.Amount, RuleField.Account, RuleField.ToAccount, RuleField.Comment, RuleField.Step, RuleField.StartDate -> true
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
