package app.moneta.feature.operations.entry.debt

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.debt.DebtLedger
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.AmountOperator
import app.moneta.feature.operations.entry.logic.AmountResult
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.table.OperationEdits
import app.moneta.feature.operations.table.logic.CategoryMenu
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

private const val NEW_PERSON = "new"
private const val NEW_PERSON_TEXT = "Новый человек"
private const val NO_CATEGORY = "Без категории"
private const val PERSON_FIELD = "person"
private const val AMOUNT_FIELD = "amount"
private const val DATE_FIELD = "date"
private const val ACCOUNT_FIELD = "account"
private const val BAD_AMOUNT = "Не похоже на сумму, например 1500,50 или 100+50"
private const val SAVE_FAILED = "Не удалось сохранить долг"
private const val NO_DATE = "Введите дату, например 24.12"

/** What a number or an expression may end with halfway through the typing. */
private const val UNFINISHED = ",.+-−–"

/** A new debt operation in the card of «Счета»: [DebtEntryViewModel] writes it, this is only its form. */
@Composable
fun DebtEntryCard(payeeId: String?, kind: String?, onClose: () -> Unit, onSaved: (payeeId: String?) -> Unit) {
    val target = remember(payeeId, kind) {
        DebtEntryTarget.New(
            payeeId?.let { PayeeId(Uuid.parse(it)) },
            kind?.let { name -> DebtEntryKind.entries.firstOrNull { it.name == name } },
        )
    }
    val edits = koinInject<OperationEdits>()
    val viewModel = koinViewModel<DebtEntryViewModel> { parametersOf(target, edits.forms) }
    val input = viewModel<DebtCardInput>(factory = viewModelFactory { initializer { DebtCardInput() } })
    val state by viewModel.state.collectAsState()
    val ready = state as? DebtEntryUiState.Ready
    val accountRepository = koinInject<AccountRepository>()
    val accounts by remember(accountRepository) { accountRepository.observeAccounts(includeArchived = true) }.collectAsState(emptyList())
    val todaySource = koinInject<TodaySource>()
    val today by remember(todaySource) { todaySource.observeToday() }.collectAsState(null)
    val currencies = accounts.associate { it.id to it.currency }
    val currency = ready?.accounts?.firstOrNull { it.selected }?.let { currencies[it.id] }
    val day = today
    if (ready == null || day == null) {
        MtCardHeader("Долг", onClose)
        return
    }
    DebtForm(viewModel, input, edits, ready, target, currency, currencies, day, onClose, onSaved)
}

@Composable
private fun DebtForm(
    viewModel: DebtEntryViewModel,
    input: DebtCardInput,
    edits: OperationEdits,
    state: DebtEntryUiState.Ready,
    target: DebtEntryTarget.New,
    currency: CurrencyCode?,
    currencies: Map<AccountId, CurrencyCode>,
    today: LocalDate,
    onClose: () -> Unit,
    onSaved: (payeeId: String?) -> Unit,
) {
    val payees = koinInject<PayeeRepository>()
    val categoryRepository = koinInject<CategoryRepository>()
    val categories by remember(categoryRepository) { categoryRepository.observeCategories(includeArchived = true) }.collectAsState(emptyList())
    val operationRepository = koinInject<OperationRepository>()
    val accountRepository = koinInject<AccountRepository>()
    val debts by remember(operationRepository) { operationRepository.observeOperations(OperationFilter(kind = OperationKind.DEBT)) }
        .collectAsState(null)
    val people by remember(payees) { payees.observePayees() }.collectAsState(null)
    val form = rememberMtFormState()
    val latestSaved by rememberUpdatedState(onSaved)
    val latest by rememberUpdatedState(state)

    val amount = currency?.let { input.parse(it) }
    val badAmount = currency != null && amount == null
    val dateText = input.dateText ?: formatShortDate(state.date)
    val newPerson = input.newName != null || state.people.isEmpty()

    // What the person the form was opened from owes or is owed, by currency; `null` while it is being read.
    fun openDebts(
        operations: List<Operation>?,
        payeeList: List<Payee>?,
        byId: Map<AccountId, CurrencyCode>,
    ): Map<CurrencyCode, Long>? {
        if (operations == null || payeeList == null) return null
        return DebtLedger.people(operations, byId, payeeList, today)
            .firstOrNull { it.payeeId == target.payeeId }?.balances.orEmpty()
            .filter { it.saldoMinor != 0L }.associate { it.currency to it.saldoMinor }
    }

    // «Вернул» or «Вернули» on an account where the person owes the other way, or nothing, would send the money
    // backwards: there the same way of the money is «Дал» or «Взял».
    fun keepSide(account: CurrencyCode?) {
        val userReturns = input.userReturns ?: return
        if (input.sideDropped || account == null) return
        val saldo = (openDebts(debts, people, currencies) ?: return)[account] ?: 0
        val kind = when {
            if (userReturns) saldo < 0 else saldo > 0 -> DebtEntryKind.RETURN
            userReturns -> DebtEntryKind.GIVE
            else -> DebtEntryKind.TAKE
        }
        viewModel.setSegment(kind.ordinal)
    }

    LaunchedEffect(viewModel) { viewModel.expandAccounts() }
    // Opened from a person: an account in the currency of their debt, so that a return does not start a second debt
    // in another one (the mockup does the same).
    LaunchedEffect(viewModel) {
        if (target.payeeId == null || input.opened) return@LaunchedEffect
        val accounts = accountRepository.observeAccounts(includeArchived = true).first()
        val byId = accounts.associate { it.id to it.currency }
        val operations = operationRepository.observeOperations(OperationFilter(kind = OperationKind.DEBT)).first()
        val open = openDebts(operations, payees.observePayees().first(), byId).orEmpty()
        if (target.kind == DebtEntryKind.RETURN && open.isNotEmpty()) input.userReturns = open.values.all { it < 0 }
        // Only the currencies of the side the button named.
        val wanted = when (input.userReturns) {
            true -> open.filterValues { it < 0 }.keys
            false -> open.filterValues { it > 0 }.keys
            null -> open.keys
        }
        var selected = latest.accounts.firstOrNull { it.selected }?.id
        // Typed already: the currency must not change under the amount.
        if (byId[selected] !in wanted && !input.accountChosen && input.amount.isEmpty()) {
            val fitting = accounts.filter { !it.archived && it.currency in wanted }
            (fitting.firstOrNull { it.inBudget } ?: fitting.firstOrNull())?.let {
                viewModel.selectAccount(it.id)
                selected = it.id
            }
        }
        input.opened = true
        input.userReturns?.let { userReturns ->
            val saldo = open[byId[selected]] ?: 0
            if (!input.sideDropped && !(if (userReturns) saldo < 0 else saldo > 0)) {
                viewModel.setSegment((if (userReturns) DebtEntryKind.GIVE else DebtEntryKind.TAKE).ordinal)
            }
        }
    }
    // The debt may change under the form (a sync).
    LaunchedEffect(currency, debts, people, input.opened) { if (!input.saving) keepSide(currency) }
    // The account may change under a typed amount: the draft is filled from the text again.
    LaunchedEffect(currency) { currency?.let { input.apply(viewModel, it) } }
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
        // The side of the return is not known yet: a moment later it will be.
        if (target.payeeId != null && target.kind == DebtEntryKind.RETURN && !input.opened) {
            form.failed()
            return
        }
        when {
            date == null -> refuse(DATE_FIELD, NO_DATE)
            account != null && input.parse(account) == null -> refuse(AMOUNT_FIELD, BAD_AMOUNT)
            typed && name.isEmpty() -> refuse(PERSON_FIELD, DebtError.NoPerson.text)
            else -> {
                input.fail(null, null)
                // The text on the screen is the source of what is written.
                account?.let { input.apply(viewModel, it) }
                keepSide(account)
                viewModel.setDate(date)
                input.save(viewModel, payees, now, name.takeIf { typed }) { form.failed() }
            }
        }
    }

    // Ctrl/Cmd+Z right after «Сохранить» means this debt: it waits for the write, or is dropped while nothing is being
    // written yet, and never reaches the edit before.
    fun saving(): Boolean = input.saving || viewModel.saving.value
    fun undoWhileSaving(): Boolean = edits.undoAfterWrites() || saving()
    MtShortcuts { it == MtShortcut(Key.Z, command = true) && undoWhileSaving() }

    Box(
        // Before the text field, which keeps Ctrl/Cmd+Z for itself.
        Modifier.onPreviewKeyEvent { event ->
            (event.isUndo && saving()).also { if (it && event.type == KeyEventType.KeyDown) undoWhileSaving() }
        },
    ) {
        MtCardForm(
            title = "Долг",
            // Not `viewModel.edited`: the account picked for the person above is not something the user would lose.
            dirty = input.touched || input.amount.isNotBlank() || !input.newName.isNullOrBlank() || input.dateText != null,
            onSave = ::save,
            onClose = {
                // «Отмена» while the debt is being written: closing would leave it without its undo step.
                if (input.saving || viewModel.saving.value) return@MtCardForm
                viewModel.discard()
                onClose()
            },
            state = form,
        ) {
            MtChipsFormField(
                label = "Что происходит",
                options = DebtEntryKind.entries,
                selected = DebtEntryKind.entries[state.segmentIndex],
                onSelect = {
                    input.sideDropped = true
                    if (it.ordinal != state.segmentIndex) input.touched = true
                    viewModel.setSegment(it.ordinal)
                },
                optionText = { state.segments[it.ordinal] },
            )
            val people = state.people.associateBy { it.id.value.toString() }
            MtChipsFormField(
                label = "Кто",
                options = people.keys.toList() + NEW_PERSON,
                selected = if (newPerson) NEW_PERSON else state.people.firstOrNull { it.selected }?.id?.value?.toString(),
                onSelect = { key ->
                    input.fail(null, null)
                    val person = people[key]
                    if (person != null) {
                        if (!person.selected) {
                            input.touched = true
                            input.sideDropped = true
                        }
                        input.newName = null
                        viewModel.selectPerson(person.id)
                    } else if (input.newName == null) {
                        input.newName = ""
                        input.sideDropped = true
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
                    onValueChange = { name ->
                        input.fail(null, null)
                        input.newName = name
                        input.sideDropped = true
                        // A name of someone with debts chooses them at once, so that the saldo and the direction are theirs.
                        val known = state.people.firstOrNull { it.name.sameName(name) }
                        if (known != null) {
                            viewModel.selectPerson(known.id)
                        } else if (state.people.any { it.selected }) {
                            viewModel.addPerson("")
                        }
                    },
                    modifier = Modifier.formField(form, PERSON_FIELD),
                    placeholder = "Как зовут",
                    error = input.errorOf(PERSON_FIELD),
                    hint = state.amount.labelEnd,
                )
            }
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
                hint = listOfNotNull(currency?.let { total(amount, it) }, state.hint).joinToString(" · ").ifEmpty { null },
                trailing = state.amount.currency,
                keyboardType = KeyboardType.Decimal,
            )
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
                            if (!chip.selected) input.touched = true
                            input.accountChosen = true
                            viewModel.selectAccount(chip.id)
                            // At once: the draft has just been cut to the digits of the new currency.
                            currencies[chip.id]?.let {
                                input.apply(viewModel, it)
                                keepSide(it)
                            }
                        },
                    )
                },
                modifier = Modifier.formField(form, ACCOUNT_FIELD),
                placeholder = "Выберите счёт",
                error = input.errorOf(ACCOUNT_FIELD),
                hint = state.freeNote,
            )
            state.envelope?.let { envelope ->
                val colors = MonetaTheme.extendedColors
                MtMenuFormField(
                    label = "Из какого конверта",
                    value = categories.firstOrNull { it.id == envelope.selectedId }?.name ?: NO_CATEGORY,
                    entries = CategoryMenu.entries(
                        mode = CategoryMode.Expense,
                        categories = categories,
                        current = envelope.selectedId,
                        guess = null,
                        envelopes = emptyMap(),
                        colorOf = { colors.category(it) },
                        noneTitle = NO_CATEGORY,
                        onPick = {
                            if (it != envelope.selectedId) input.touched = true
                            viewModel.selectCategory(it)
                        },
                    ),
                    searchHint = "Категория",
                )
            }
            input.errorOf(null)?.let {
                Text(it, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.error)
            }
        }
    }
}

private val KeyEvent.isUndo: Boolean get() = key == Key.Z && (isCtrlPressed || isMetaPressed) && !isShiftPressed

private fun String.sameName(other: String): Boolean = trim().lowercase() == other.trim().lowercase()

private fun fieldOf(message: String): String? = when (message) {
    DebtError.NoPerson.text -> PERSON_FIELD
    DebtError.NoAmount.text, DebtError.NotPositive.text, DebtError.TooLarge.text -> AMOUNT_FIELD
    DebtError.NoAccount.text -> ACCOUNT_FIELD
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

    /** A chip or a menu has changed something. */
    var touched by mutableStateOf(false)

    /** By the user: it is not picked for them then. */
    var accountChosen = false

    /** The account and the side of the person the card was opened from are settled. */
    var opened by mutableStateOf(false)

    /** The side named by «Вернул» (`true`) or «Вернули» the card was opened with; `null` — opened by another. */
    var userReturns: Boolean? = null

    /** The user has said who or what themselves: the side is theirs to watch. */
    var sideDropped = false

    /** `null` — the date of the draft, not typed over. */
    var dateText by mutableStateOf<String?>(null)

    /** `null` — a person is chosen by a chip. */
    var newName by mutableStateOf<String?>(null)

    /** «Сохранить» is pressed and not answered yet. */
    var saving by mutableStateOf(false)

    private var failure by mutableStateOf<Pair<String?, String>?>(null)

    fun fail(field: String?, text: String?) {
        failure = text?.let { field to it }
    }

    /** [field] `null` — a failure no field is at fault for. */
    fun errorOf(field: String?): String? = failure?.takeIf { it.first == field }?.second

    fun parse(currency: CurrencyCode): AmountExpression? = AmountExpression.parse(amount, CurrencyMinorUnits.of(currency), currency)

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
