package app.moneta.feature.operations.entry.debt

import androidx.compose.foundation.layout.Box
import app.moneta.feature.operations.entry.EntryDateField
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.focusable
import app.moneta.core.designsystem.component.amountKeys
import app.moneta.core.designsystem.component.amountPaste
import app.moneta.core.designsystem.component.RuDatePickerDialog
import app.moneta.core.designsystem.component.MtSegmentedButton
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalTouchInput
import app.moneta.core.designsystem.component.LocalFingerOnly
import app.moneta.core.designsystem.component.LocalAmountFieldColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.component.LocalFormLabels
import app.moneta.core.designsystem.component.MtFormLabels
import app.moneta.core.designsystem.component.MtCardForm
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.MtChipsFormField
import app.moneta.core.designsystem.component.MtDateFormField
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtMenuFormField
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.MtTextFormField
import app.moneta.core.designsystem.component.formField
import app.moneta.core.designsystem.component.formatShortDate
import app.moneta.core.designsystem.component.parseShortDate
import app.moneta.core.designsystem.component.rememberMtFormState
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.feature.operations.entry.KindsWithDebt
import app.moneta.feature.operations.entry.keepsUndo
import app.moneta.feature.operations.entry.kindOptions
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.AmountOperator
import app.moneta.feature.operations.entry.logic.AmountResult
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.table.OperationEdits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

private const val NEW_PERSON = "new"
private const val PERSON_FIELD = "person"
private const val AMOUNT_FIELD = "amount"
private const val DATE_FIELD = "date"
private const val ACCOUNT_FIELD = "account"
private const val COMMENT_FIELD = "comment"
private const val BAD_AMOUNT = "Не похоже на сумму, например 1500,50 или 100+50"
private const val SAVE_FAILED = "Не удалось сохранить долг"
private const val NO_DATE = "Введите дату, например 24.12"

/** What a number or an expression may end with halfway through the typing. */
private const val UNFINISHED = ",.+-−–"

/** What was typed elsewhere before the debt. [person] — a name nobody has yet, [accountId] — chosen by the user. */
class DebtPrefill(
    val amount: String,
    val date: LocalDate,
    val accountId: String?,
    val person: String = "",
    val comment: String = "",
    /** The envelope chosen by the user, of those a given debt may be taken from. */
    val categoryId: String? = null,
    /** The debt is in the database. [DebtEntryCard]'s `onSaved` does not come if the user was leaving when it was saved. */
    val onWritten: () -> Unit = {},
    /** The form is filled anew when it changes, and never twice from one turn: a user may have typed over it. */
    internal val turn: Int = 0,
    /** Given by an earlier turn and taken off since: they go, unless the user has put another in their place. */
    internal val gonePerson: String = "",
    internal val goneCategoryId: String? = null,
)

/** A new debt operation in the card of «Счета»: [DebtEntryViewModel] writes it, this is only its form. */
@Composable
fun DebtEntryCard(payeeId: String?, kind: String?, onClose: () -> Unit, onSaved: (payeeId: String?) -> Unit, prefill: DebtPrefill? = null) =
    DebtEntryCard(payeeId, kind, onClose, onSaved, prefill, onKind = null)

/** What the debt form gives back when another kind of operation is chosen in it. */
internal class DebtTyped(val amount: AmountExpression?, val date: LocalDate, val accountId: AccountId?, val comment: String, val edited: Boolean)

/**
 * [onKind] — the debt is one of the kinds of a new operation: the form starts with their switch. [alsoEdited] — their own
 * form has something typed, which goes with this one. Another [key] is another draft. [onUntouched] — the form has left the
 * screen with nothing typed.
 */
@Composable
internal fun DebtEntryCard(
    payeeId: String?,
    kind: String?,
    onClose: () -> Unit,
    onSaved: (payeeId: String?) -> Unit,
    prefill: DebtPrefill?,
    key: String? = null,
    onUntouched: () -> Unit = {},
    alsoEdited: Boolean = false,
    asked: Int = 0,
    onKind: ((EntryKind, DebtTyped) -> Unit)?,
) {
    val title = if (onKind == null) "Долг" else "Новая операция"
    val target = remember(payeeId, kind) {
        DebtEntryTarget.New(
            payeeId?.let { PayeeId(Uuid.parse(it)) },
            kind?.let { name -> DebtEntryKind.entries.firstOrNull { it.name == name } },
        )
    }
    val edits = koinInject<OperationEdits>()
    val viewModel = koinViewModel<DebtEntryViewModel>(key = key) { parametersOf(target, edits.forms) }
    val input = viewModel<DebtCardInput>(key = key?.let { "$it-input" }, factory = viewModelFactory { initializer { DebtCardInput() } })
    val state by viewModel.state.collectAsState()
    val ready = state as? DebtEntryUiState.Ready
    val accountRepository = koinInject<AccountRepository>()
    val accounts by remember(accountRepository) { accountRepository.observeAccounts(includeArchived = true) }.collectAsState(emptyList())
    val todaySource = koinInject<TodaySource>()
    val today by remember(todaySource) { todaySource.observeToday() }.collectAsState(null)
    val currencies = accounts.associate { it.id to it.currency }
    val currency = ready?.accounts?.firstOrNull { it.selected }?.let { currencies[it.id] }
    val day = today
    // Without the accounts the one of [prefill] would be silently lost for the default one.
    if (ready == null || day == null || prefill != null && accounts.isEmpty()) {
        MtCardHeader(title, onClose)
        return
    }
    DebtForm(viewModel, input, edits, ready, currency, currencies, day, onClose, onSaved, prefill, title, alsoEdited, asked, onUntouched, onKind)
}

@Composable
private fun DebtForm(
    viewModel: DebtEntryViewModel,
    input: DebtCardInput,
    edits: OperationEdits,
    state: DebtEntryUiState.Ready,
    currency: CurrencyCode?,
    currencies: Map<AccountId, CurrencyCode>,
    today: LocalDate,
    onClose: () -> Unit,
    onSaved: (payeeId: String?) -> Unit,
    prefill: DebtPrefill?,
    title: String,
    alsoEdited: Boolean,
    asked: Int,
    onUntouched: () -> Unit,
    onKind: ((EntryKind, DebtTyped) -> Unit)?,
) {
    val payees = koinInject<PayeeRepository>()
    val categoryRepository = koinInject<CategoryRepository>()
    val categories by remember(categoryRepository) { categoryRepository.observeCategories(includeArchived = true) }.collectAsState(emptyList())
    val form = rememberMtFormState()
    // With a keyboard the amount is typed into the draft, as in the other forms of a wide window; a finger has a field.
    val typesKeys = !LocalTouchInput.current && !LocalFingerOnly.current
    val shell = LocalLeaveGuard.current
    val amountFocus = remember { FocusRequester() }
    var datePicker by remember { mutableStateOf(false) }
    val edited by viewModel.edited.collectAsState()
    val latestSaved by rememberUpdatedState(onSaved)
    val latest by rememberUpdatedState(state)
    val written by rememberUpdatedState(prefill?.onWritten ?: {})

    val amount = currency?.let { input.parse(it) }
    val badAmount = currency != null && amount == null
    val dateText = input.dateText ?: formatShortDate(state.date)
    val newPerson = input.newName != null || state.people.isEmpty()

    LaunchedEffect(viewModel, prefill) {
        viewModel.expandAccounts()
        prefill?.let { input.fill(viewModel, it, currencies, currency) }
    }
    DisposableEffect(viewModel) {
        onDispose { if (!viewModel.edited.value && !input.isTyped) onUntouched() }
    }
    val opened = remember { asked }
    LaunchedEffect(asked) {
        if (asked == opened) return@LaunchedEffect
        withFrameNanos {}
        form.refocus()
    }
    // The account may change under a typed amount: the draft is filled from the text again.
    LaunchedEffect(currency) { if (!typesKeys) currency?.let { input.apply(viewModel, it) } }
    LaunchedEffect(viewModel) {
        launch {
            viewModel.messages.collect { text ->
                input.saving = false
                val field = fieldOf(text)
                input.fail(field, text)
                form.failed(field)
            }
        }
        launch {
            viewModel.closed.collect {
                written()
                // The debt is written: a failure to tell whose it is must not keep the form.
                val id = latest.people.firstOrNull { it.selected }?.id ?: try {
                    (input.newName?.trim() ?: latest.newPerson)?.let { payees.findByName(it) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Throwable) {
                    null
                }
                input.saving = false
                form.saved { latestSaved(id?.value?.toString()) }
            }
        }
    }

    fun refuse(field: String, text: String) {
        input.fail(field, text)
        form.failed(field)
    }

    // Everything is read anew: Enter may come in the same frame as the last change, before the recomposition.
    fun save() {
        val now = viewModel.state.value as? DebtEntryUiState.Ready ?: state
        val account = now.accounts.firstOrNull { it.selected }?.let { currencies[it.id] }
        val date = parseShortDate(input.dateText ?: formatShortDate(now.date), today)
        val name = input.newName.orEmpty().trim()
        val typed = input.newName != null || now.people.isEmpty()
        when {
            date == null -> refuse(DATE_FIELD, NO_DATE)
            !typesKeys && account != null && input.parse(account) == null -> refuse(AMOUNT_FIELD, BAD_AMOUNT)
            typed && name.isEmpty() -> refuse(PERSON_FIELD, DebtError.NoPerson.text)
            else -> {
                input.fail(null, null)
                // The text on the screen is the source of what is written.
                if (!typesKeys) account?.let { input.apply(viewModel, it) }
                viewModel.setDate(date)
                input.save(viewModel, payees, now, name.takeIf { typed }) { form.failed() }
            }
        }
    }

    fun typeName(name: String) {
        input.fail(null, null)
        input.newName = name
        // A name of someone with debts chooses them at once, so that the saldo and the direction are theirs.
        val known = state.people.firstOrNull { it.name.sameName(name) }
        if (known != null) {
            viewModel.selectPerson(known.id)
        } else if (state.people.any { it.selected }) {
            viewModel.addPerson("")
        }
    }

    fun choose(kind: EntryKind) {
        val now = viewModel.state.value as? DebtEntryUiState.Ready ?: state
        val account = now.accounts.firstOrNull { it.selected }?.id
        val date = input.dateText?.let { parseShortDate(it, today) } ?: now.date.takeIf { input.dateText == null }
        val amountNow = if (typesKeys) viewModel.typed?.amount?.finished() else account?.let(currencies::get)?.let(input::finished)
        when {
            input.saving || viewModel.saving.value -> Unit
            date == null -> refuse(DATE_FIELD, NO_DATE)
            !typesKeys && account != null && amountNow == null -> refuse(AMOUNT_FIELD, BAD_AMOUNT)
            else -> onKind?.invoke(kind, DebtTyped(amountNow, date, account, now.comment, viewModel.edited.value || input.isTyped))
        }
    }

    // Ctrl/Cmd+Z right after «Сохранить» means this debt: it waits for the write, or is dropped while nothing is being
    // written yet, and never reaches the edit before.
    fun saving(): Boolean = input.saving || viewModel.saving.value
    fun undoWhileSaving(): Boolean = edits.undoAfterWrites() || saving()
    MtShortcuts { it == MtShortcut(Key.Z, command = true) && undoWhileSaving() }

    fun focusAmount() {
        amountFocus.requestFocus()
    }
    val amountKeys = Modifier.amountKeys(
        onKey = { key ->
            if (!saving() && shell?.asking != true) {
                input.fail(null, null)
                viewModel.onKey(key)
            }
        },
        onClear = { if (!saving() && shell?.asking != true) viewModel.clearAmount() },
    )

    // With a finger the amount is a text field, which pastes by itself.
    val paste = if (typesKeys) {
        Modifier.amountPaste { text ->
            if (!saving() && shell?.asking != true) {
                input.fail(null, null)
                viewModel.paste(text)
            }
        }
    } else {
        Modifier
    }

    Box(
        // Before the text field, which keeps Ctrl/Cmd+Z for itself.
        Modifier.onPreviewKeyEvent { event ->
            (event.isUndo && saving()).also { if (it && event.type == KeyEventType.KeyDown) undoWhileSaving() }
        }.then(if (typesKeys) amountKeys else Modifier).then(paste)
            .keepsUndo { (edited || input.isTyped || alsoEdited) && !saving() },
    ) {
        // The amount is a card on the fill of the column, as in the entry form.
        CompositionLocalProvider(LocalFormLabels provides MtFormLabels.Start, LocalAmountFieldColor provides MonetaTheme.colors.surface) {
            MtCardForm(
                title = title,
                dirty = edited || input.isTyped || alsoEdited,
                onSave = ::save,
                onClose = {
                    // «Отмена» while the debt is being written: closing would leave it without its undo step.
                    if (input.saving) return@MtCardForm
                    viewModel.discard()
                    onClose()
                },
                state = form,
                asksInDialog = true,
            ) {
                if (onKind != null) {
                    KindsWithDebt(kindOptions.size) { index ->
                        EntryKind.entries.getOrNull(index)?.let(::choose)
                    }
                }
                if (typesKeys) {
                    MtSegmentedButton(state.segments, state.segmentIndex, showCheck = false, onSelect = {
                        viewModel.setSegment(it)
                        focusAmount()
                    })
                    DebtAmountField(
                        state,
                        onPlace = { value, position ->
                            focusAmount()
                            viewModel.placeCaret(value, position)
                        },
                        modifier = Modifier
                            .formField(form, AMOUNT_FIELD, first = true)
                            .focusRequester(amountFocus)
                            .focusable()
                            .semantics { contentDescription = state.amount.label }
                            .pointerInput(Unit) {
                                detectTapGestures {
                                    focusAmount()
                                    viewModel.openKeypad()
                                }
                            },
                        error = input.errorOf(AMOUNT_FIELD),
                    )
                    DebtPersonFields(
                        state,
                        newName = input.newName ?: "".takeIf { state.people.isEmpty() },
                        onSelect = { id ->
                            input.fail(null, null)
                            input.newName = null
                            viewModel.selectPerson(id)
                            focusAmount()
                        },
                        onNew = {
                            input.fail(null, null)
                            if (input.newName == null) {
                                input.newName = ""
                                // Nobody is chosen until the name says who.
                                if (state.people.any { it.selected } || state.newPerson != null) viewModel.addPerson("")
                            }
                        },
                        onName = { name -> typeName(name) },
                        modifier = Modifier.formField(form, if (newPerson) "people" else PERSON_FIELD),
                        nameModifier = Modifier.formField(form, PERSON_FIELD),
                        error = input.errorOf(PERSON_FIELD),
                    )
                    DebtAccountField(
                        state,
                        onSelect = { id ->
                            input.fail(null, null)
                            viewModel.selectAccount(id)
                            focusAmount()
                        },
                        modifier = Modifier.formField(form, ACCOUNT_FIELD),
                        currencyOf = { currencies[it]?.let(::currencySymbol) },
                        error = input.errorOf(ACCOUNT_FIELD),
                    )
                    DebtEnvelopeField(state, onPick = {
                        viewModel.selectCategory(it)
                        focusAmount()
                    })
                    MtTextFormField("Комментарий", state.comment, viewModel::setComment, Modifier.formField(form, COMMENT_FIELD))
                    EntryDateField(state.date, state.futureNote) { datePicker = true }
                    input.errorOf(null)?.let {
                        Text(it, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.error)
                    }
                    return@MtCardForm
                }
                MtChipsFormField(
                    label = "Что происходит",
                    options = DebtEntryKind.entries,
                    selected = DebtEntryKind.entries[state.segmentIndex],
                    onSelect = { viewModel.setSegment(it.ordinal) },
                    optionText = { state.segments[it.ordinal] },
                )
                MtTextFormField(
                    label = state.amount.label,
                    value = input.amount,
                    onValueChange = { text ->
                        input.fail(null, null)
                        input.amount = text
                        currency?.let { input.apply(viewModel, it) }
                    },
                    modifier = Modifier.formField(form, AMOUNT_FIELD, first = true),
                    error = input.errorOf(AMOUNT_FIELD) ?: BAD_AMOUNT.takeIf { badAmount && input.amount.trim().lastOrNull()?.let { it !in UNFINISHED } == true },
                    hint = listOfNotNull(
                        listOfNotNull(currency?.let { total(amount, it) }, state.hint).joinToString(" · ").ifEmpty { null },
                        state.otherCurrencyNote,
                    ).joinToString("\n").ifEmpty { null },
                    trailing = state.amount.currency,
                    keyboardType = KeyboardType.Decimal,
                )
                val people = state.people.associateBy { it.id.value.toString() }
                MtChipsFormField(
                    label = "Человек",
                    options = people.keys.toList() + NEW_PERSON,
                    selected = if (newPerson) NEW_PERSON else state.people.firstOrNull { it.selected }?.id?.value?.toString(),
                    onSelect = { key ->
                        input.fail(null, null)
                        val person = people[key]
                        if (person != null) {
                            input.newName = null
                            viewModel.selectPerson(person.id)
                        } else if (input.newName == null) {
                            input.newName = ""
                            // Nobody is chosen until the name says who: the saldo of the last chip must not stay on screen.
                            if (state.people.any { it.selected } || state.newPerson != null) viewModel.addPerson("")
                        }
                    },
                    optionText = { people[it]?.name ?: NEW_PERSON_TEXT },
                    modifier = Modifier.formField(form, if (newPerson) "people" else PERSON_FIELD),
                    error = input.errorOf(PERSON_FIELD).takeIf { !newPerson },
                    hint = state.amount.labelEnd.takeIf { !newPerson },
                )
                if (newPerson) {
                    MtTextFormField(
                        label = "Имя",
                        value = input.newName.orEmpty(),
                        onValueChange = { name -> typeName(name) },
                        modifier = Modifier.formField(form, PERSON_FIELD),
                        placeholder = "Как зовут",
                        error = input.errorOf(PERSON_FIELD),
                        hint = state.amount.labelEnd,
                    )
                }
                MtMenuFormField(
                    label = "Счёт",
                    value = state.accounts.firstOrNull { it.selected }?.name.orEmpty(),
                    entries = state.accounts.map { chip ->
                        MtMenuEntry.Item(
                            text = chip.name,
                            icon = chip.icon,
                            trailing = currencies[chip.id]?.let(::currencySymbol),
                            selected = chip.selected,
                            onClick = {
                                input.fail(null, null)
                                viewModel.selectAccount(chip.id)
                                // At once: the draft has just been cut to the digits of the new currency.
                                currencies[chip.id]?.let { input.apply(viewModel, it) }
                            },
                        )
                    },
                    modifier = Modifier.formField(form, ACCOUNT_FIELD),
                    placeholder = "Выберите счёт",
                    error = input.errorOf(ACCOUNT_FIELD),
                    hint = state.freeNote,
                )
                DebtEnvelopeField(state, viewModel::selectCategory)
                MtTextFormField("Комментарий", state.comment, viewModel::setComment, Modifier.formField(form, COMMENT_FIELD))
                MtDateFormField(
                    label = "Дата",
                    text = dateText,
                    onValueChange = { text, date ->
                        input.fail(null, null)
                        input.dateText = text
                        date?.let(viewModel::setDate)
                    },
                    today = today,
                    modifier = Modifier.formField(form, DATE_FIELD),
                    error = input.errorOf(DATE_FIELD),
                    hint = state.futureNote,
                )
                input.errorOf(null)?.let {
                    Text(it, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.error)
                }
            }
        }
    }
    if (datePicker) {
        RuDatePickerDialog(
            state.date,
            onPick = {
                input.fail(null, null)
                input.dateText = null
                viewModel.setDate(it)
            },
            onDismiss = {
                datePicker = false
                focusAmount()
            },
            maxDate = state.lastDay,
        )
    }
}

/** Without the sign the typing has stopped at. */
private fun AmountExpression.finished(): AmountExpression =
    if (operators.isNotEmpty() && operands.last().isEmpty()) copy(operands = operands.dropLast(1), operators = operators.dropLast(1)) else this

private val KeyEvent.isUndo: Boolean get() = key == Key.Z && (isCtrlPressed || isMetaPressed) && !isShiftPressed

private fun String.sameName(other: String): Boolean = trim().lowercase() == other.trim().lowercase()

private fun fieldOf(message: String): String? = when (message) {
    DebtError.NoPerson.text, PERSON_GONE -> PERSON_FIELD
    DebtError.NoAmount.text, DebtError.NotPositive.text, DebtError.TooLarge.text -> AMOUNT_FIELD
    DebtError.NoAccount.text, DebtError.AccountGone.text -> ACCOUNT_FIELD
    else -> null
}

/** «= 150 ֏» under a typed expression: what is written is what is shown. */
private fun total(amount: AmountExpression?, currency: CurrencyCode): String? {
    if (amount == null || amount.operators.isEmpty()) return null
    val result = amount.evaluate(CurrencyMinorUnits.of(currency)) as? AmountResult.Value ?: return null
    return "= " + formatAmount(Money(result.minor, currency), AmountSign.None)
}

/** What the form holds as typed: the draft of [DebtEntryViewModel] has only what could be read from it. */
internal class DebtCardInput : ViewModel() {
    var amount by mutableStateOf("")

    /** `null` — the date of the draft, not typed over. */
    var dateText by mutableStateOf<String?>(null)

    /** `null` — a person is chosen by a chip. */
    var newName by mutableStateOf<String?>(null)

    val isTyped: Boolean get() = amount.isNotBlank() || !newName.isNullOrBlank() || dateText != null

    /** «Сохранить» is pressed and not answered yet. */
    var saving by mutableStateOf(false)

    private var failure by mutableStateOf<Pair<String?, String>?>(null)

    fun fail(field: String?, text: String?) {
        failure = text?.let { field to it }
    }

    /** [field] `null` — a failure no field is at fault for. */
    fun errorOf(field: String?): String? = failure?.takeIf { it.first == field }?.second

    fun parse(currency: CurrencyCode): AmountExpression? = AmountExpression.parse(amount, CurrencyMinorUnits.of(currency), currency)

    /** [parse] without the sign or the comma the typing has stopped at. */
    fun finished(currency: CurrencyCode): AmountExpression? =
        AmountExpression.parse(amount.trimEnd { it in UNFINISHED || it.isWhitespace() }, CurrencyMinorUnits.of(currency), currency)

    private var filled: Int? = null

    /** Once for a turn of [prefill], over the account the view model has picked itself; [shown] — the currency of that one. */
    fun fill(viewModel: DebtEntryViewModel, prefill: DebtPrefill, currencies: Map<AccountId, CurrencyCode>, shown: CurrencyCode?) {
        if (filled == prefill.turn || currencies.isEmpty()) return
        filled = prefill.turn
        val account = prefill.accountId?.let { AccountId(Uuid.parse(it)) }?.takeIf { it in currencies }
        account?.let(viewModel::selectAccount)
        dateText = null
        viewModel.setDate(prefill.date)
        prefill.goneCategoryId?.let { viewModel.takeOffCategory(CategoryId(Uuid.parse(it))) }
        if (prefill.gonePerson.isNotEmpty() && newName == prefill.gonePerson) newName = null
        prefill.categoryId?.let { viewModel.selectCategory(CategoryId(Uuid.parse(it))) }
        viewModel.setComment(prefill.comment)
        if (prefill.person.isNotBlank()) newName = prefill.person
        amount = prefill.amount
        (account?.let(currencies::get) ?: shown)?.let { apply(viewModel, it) }
    }

    /** Types [amount] into the draft anew. A text that cannot be read leaves no amount there. */
    fun apply(viewModel: DebtEntryViewModel, currency: CurrencyCode) {
        viewModel.clearAmount()
        val parsed = parse(currency) ?: return
        parsed.operands.forEachIndexed { index, operand ->
            if (index > 0) {
                viewModel.onKey(if (parsed.operators[index - 1] == AmountOperator.Plus) KeypadKey.Plus else KeypadKey.Minus)
            }
            operand.forEach { viewModel.onKey(if (it == ',') KeypadKey.Comma else KeypadKey.Digit(it.digitToInt())) }
        }
    }

    /** [name] — of the person typed in the form, `null` when one is chosen by a chip. */
    fun save(viewModel: DebtEntryViewModel, payees: PayeeRepository, state: DebtEntryUiState.Ready, name: String?, onFailed: () -> Unit) {
        saving = true
        if (name == null) {
            viewModel.save()
            return
        }
        viewModelScope.launch {
            try {
                val known = state.people.firstOrNull { it.name.sameName(name) }?.id ?: payees.findByName(name)
                if (known != null) {
                    viewModel.selectPerson(known)
                } else {
                    viewModel.addPerson(name)
                    // Or chosen: someone of this name may have appeared meanwhile.
                    viewModel.state.first { ready ->
                        ready is DebtEntryUiState.Ready &&
                            (ready.newPerson == name || ready.people.any { it.selected && it.name.sameName(name) })
                    }
                }
                viewModel.save()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                // Throwable: a failure in the browser's database is not an Exception.
                saving = false
                fail(null, SAVE_FAILED)
                onFailed()
            }
        }
    }
}
