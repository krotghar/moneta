package app.moneta.feature.operations.ios

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.ios.IosCompactKeypad
import app.moneta.core.designsystem.ios.IosKeypad
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.feature.operations.entry.EntryTarget
import app.moneta.feature.operations.entry.EntryUiState
import app.moneta.feature.operations.entry.EntryViewModel
import app.moneta.feature.operations.entry.debt.DebtEntryKind
import app.moneta.feature.operations.entry.debt.DebtEntryTarget
import app.moneta.feature.operations.entry.debt.DebtEntryUiState
import app.moneta.feature.operations.entry.debt.DebtEntryViewModel
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.EntryDraft
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.picker.CategoryAllViewModel
import app.moneta.feature.operations.picker.PayeePickerArgs
import app.moneta.feature.operations.picker.PayeePickerViewModel
import app.moneta.feature.operations.picker.TagPickerViewModel
import app.moneta.feature.operations.table.OperationEdits
import kotlin.uuid.Uuid
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import platform.UIKit.UIViewController

/** What the entry sheet opens on, by the ids the native shell can keep. */
sealed interface IosEntryTarget {
    /** A new operation; without a [kind] — an expense. */
    data class New(
        val kind: IosEntryKind? = null,
        val accountId: String? = null,
        val toAccountId: String? = null,
        val categoryId: String? = null,
        val goalId: String? = null,
    ) : IosEntryTarget

    /** A new debt; [kind] — `GIVE`, `TAKE` or `RETURN`, from the card of a person. */
    data class Debt(val personId: String?, val kind: String?) : IosEntryTarget
    data class Edit(val operationId: String) : IosEntryTarget
    data class Repeat(val operationId: String) : IosEntryTarget

    /** «Провести» with the form; [planned] — a payment planned once keeps its day, and a day to come moves it. */
    data class Post(val ruleId: String, val date: String, val planned: Boolean = false) : IosEntryTarget
}

enum class IosEntryKind { Expense, Income, Transfer }

/** A day for the native calendar. */
data class IosDay(val year: Int, val month: Int, val day: Int) {
    internal constructor(date: LocalDate) : this(date.year, date.month.ordinal + 1, date.day)
}

/** The state of the native bar of the sheet. */
class IosEntryBar(
    val title: String,
    val dateLabel: String,
    val day: IosDay,
    /** The last day the calendar offers; `null` — any. */
    val lastDay: IosDay?,
    val isEdit: Boolean,
    val canSave: Boolean,
    val keypadVisible: Boolean,
    /** Something typed would be lost: the sheet asks before it closes. */
    val edited: Boolean,
    /** A write is under way: the sheet must stay until it ends. */
    val saving: Boolean,
    /** What the key of the keypad does. */
    val doneLabel: String,
    val look: IosEntryLook = IosEntryLook.Current,
)

/** What the entry asks of the native shell. */
interface IosEntryNavigator {
    fun showBar(bar: IosEntryBar)
    fun openDate()
    fun openCategories()
    fun openPayee()
    fun openTags()

    /** Asks the name of a person who is not in the list. */
    fun askPerson()
    fun showMessage(text: String)

    /** Saved or deleted, or there is nothing to show. */
    fun close()
}

/** The entry sheet for the native shell: the form, the keypad under it and the lists it opens, over one model. */
@OptIn(ExperimentalCoroutinesApi::class)
class IosEntryScreen(private val koin: Koin, private val target: IosEntryTarget, private val navigator: IosEntryNavigator) : IosScreen() {
    private val form = MutableStateFlow<SheetForm?>(null)
    private val edits: OperationEdits = koin.get()

    /** Probe: the look before the form is read. */
    val firstLook: IosEntryLook = if (target is IosEntryTarget.Debt) IosEntryLook.Current else IosEntryLook.chosen()

    /** The last save was answered with a message. */
    private var refused = false

    init {
        scope.launch {
            if (target is IosEntryTarget.Debt) return@launch show(debtForm(target.toDebt()))
            val opened = entryTarget() ?: return@launch gone()
            val operation = OperationForm(keep("entry", koin.get<EntryViewModel> { parametersOf(opened, edits.forms) }))
            // A debt of the feed is known as one only when it is read.
            when (val state = operation.model.state.first { it !is EntryUiState.Loading }) {
                is EntryUiState.Debt -> show(debtForm(state.target))
                is EntryUiState.NotFound -> gone()
                else -> show(operation)
            }
        }
    }

    private fun gone() {
        navigator.showMessage("Операция не найдена")
        navigator.close()
    }

    private suspend fun debtForm(target: DebtEntryTarget): SheetForm? {
        val model = keep("debt", koin.get<DebtEntryViewModel> { parametersOf(target, edits.forms) })
        val known = model.state.first { it !is DebtEntryUiState.Loading } is DebtEntryUiState.Ready
        return if (known) DebtSheetForm(model) else null
    }

    private suspend fun show(opened: SheetForm?) {
        if (opened == null) return gone()
        form.value = opened
        coroutineScope {
            launch {
                opened.messages.collect {
                    refused = true
                    navigator.showMessage(it)
                }
            }
            launch {
                opened.closed.collect {
                    if (!refused) Haptics.success()
                    navigator.close()
                }
            }
            opened.bar.collect { bar -> bar?.let(navigator::showBar) }
        }
    }

    private fun IosEntryTarget.Debt.toDebt() = DebtEntryTarget.New(
        payeeId = personId?.let { PayeeId(Uuid.parse(it)) },
        kind = DebtEntryKind.entries.firstOrNull { it.name == kind },
    )

    private suspend fun entryTarget(): EntryTarget? = when (target) {
        is IosEntryTarget.New -> EntryTarget.NewOfKind(
            kind = when (target.kind) {
                IosEntryKind.Income -> EntryKind.Income
                IosEntryKind.Transfer -> EntryKind.Transfer
                IosEntryKind.Expense, null -> EntryKind.Expense
            },
            accountId = target.accountId?.let { AccountId(Uuid.parse(it)) },
            toAccountId = target.toAccountId?.let { AccountId(Uuid.parse(it)) },
            categoryId = target.categoryId?.let { CategoryId(Uuid.parse(it)) },
            goalId = target.goalId?.let { SavingsGoalId(Uuid.parse(it)) },
        )
        is IosEntryTarget.Debt -> null
        is IosEntryTarget.Edit -> EntryTarget.Edit(operationId(target.operationId))
        is IosEntryTarget.Post -> EntryTarget.Post(RecurringOperationId(Uuid.parse(target.ruleId)), LocalDate.parse(target.date), target.planned)
        is IosEntryTarget.Repeat -> {
            val operation = koin.get<OperationRepository>().observeOperation(operationId(target.operationId)).first()
            val accounts = koin.get<AccountRepository>().observeAccounts(includeArchived = true).first()
            val today = koin.get<TodaySource>().observeToday().first()
            operation?.let { EntryDraft.fromOperation(it, accounts) }?.let { EntryTarget.Drafted(it.repeated(today, accounts)) }
        }
    }

    fun save() {
        refused = false
        form.value?.save()
    }

    /** «Сегодня» of the calendar: the day of the family, not of the phone. */
    fun setToday() {
        scope.launch { form.value?.setDate(koin.get<TodaySource>().observeToday().first()) }
    }

    fun setDate(year: Int, month: Int, day: Int) {
        form.value?.setDate(LocalDate(year, month, day))
    }

    private fun step(step: EntryStep) = when (step) {
        EntryStep.Date -> navigator.openDate()
        EntryStep.Categories -> navigator.openCategories()
        EntryStep.Payee -> navigator.openPayee()
        EntryStep.Tags -> navigator.openTags()
        EntryStep.NewPerson -> navigator.askPerson()
    }

    override val controller: UIViewController = content(sheet = true) {
        val shown by form.collectAsState()
        shown?.Content(link, ::step)
    }

    val keypad: UIViewController = content(sheet = true) {
        val shown by form.collectAsState()
        val bar by remember { form.flatMapLatest { it?.bar ?: flowOf(null) } }.collectAsState(null)
        // At the bottom of its view: the keys move with its height, see `KeypadView`.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            if (shown?.look == IosEntryLook.Compact) {
                IosCompactKeypad(
                    onKey = { shown?.onKey(it) },
                    onDone = ::save,
                    onClear = { shown?.clearAmount() },
                    doneEnabled = bar?.canSave == true,
                    doneLabel = bar?.doneLabel ?: "Записать",
                )
                return@Box
            }
            IosKeypad(
                onKey = { shown?.onKey(it) },
                onDone = ::save,
                onClear = { shown?.clearAmount() },
                doneEnabled = bar?.canSave == true,
                doneLabel = bar?.doneLabel ?: "Записать",
            )
        }
    }

    /** «+» and «−» of the bar over the system keyboard. */
    fun typeSign(plus: Boolean) {
        operation?.input?.type(if (plus) KeypadKey.Plus else KeypadKey.Minus)
    }

    private val operation: OperationForm? get() = form.value as? OperationForm

    fun addPerson(name: String) {
        if (name.isNotBlank()) (form.value as? DebtSheetForm)?.model?.addPerson(name)
    }

    fun categories(): IosPickScreen {
        val shown = requireNotNull(form.value)
        val all = keep("categories", koin.get<CategoryAllViewModel> { parametersOf(shown.categoryMode) })
        val rows = combine(all.state, shown.left) { list, left ->
            list.items(left, shown.categoryId) { id -> picked { shown.selectCategory(id) } }
        }
        return IosPickScreen(rows, all::setQuery)
    }

    fun payees(): IosPickScreen {
        val ready = operation?.ready
        val kind = if (ready?.kind == EntryKind.Income) OperationKind.INCOME else OperationKind.EXPENSE
        val payees = keep("payees", koin.get<PayeePickerViewModel> { parametersOf(PayeePickerArgs(kind, ready?.selectedCategoryId)) })
        val rows = payees.state.map { list ->
            payeeItems(payees, list, ready?.hasPayee == true, scope) { chosen ->
                picked { if (chosen == null) operation?.model?.clearPayee() else operation?.model?.applyPayee(chosen) }
            }
        }
        return IosPickScreen(rows, payees::setQuery)
    }

    fun tags(): IosPickScreen {
        val ready = operation?.ready
        val tags = keep("tags", koin.get<TagPickerViewModel> { parametersOf(ready?.tagIds.orEmpty()) })
        tags.onChange = { operation?.model?.setTags(it) }
        val rows = tags.state.map { list ->
            list.items.mapIndexed { index, tag ->
                PickItem.Row(tag.id.value.toString(), "#${tag.name}", RowPlace.of(index, list.items.size), checked = tag.id in list.selectedIds) {
                    Haptics.selection()
                    tags.toggle(tag.id)
                }
            }
        }
        return IosPickScreen(rows, tags::setQuery)
    }

    /** Set by the native side while a list is open: a choice goes back to the form. */
    var onPicked: () -> Unit = {}

    private fun picked(choice: () -> Unit) {
        choice()
        Haptics.selection()
        onPicked()
    }
}

/** The same purchase on [today]: the rate of that day is asked anew, and an account put away since is chosen again. */
internal fun EntryDraft.repeated(today: LocalDate, accounts: List<Account>): EntryDraft {
    val live = accountId?.takeIf { id -> accounts.any { it.id == id && !it.archived } }
    val draft = copy(date = today, accountId = live, pristine = false, caret = null)
    return if (currency == null) draft else draft.copy(accountAmountManual = false, conversionSource = null, toAmount = AmountExpression())
}

/** A list pushed over the form: its rows and the search of the native bar. */
class IosPickScreen internal constructor(rows: Flow<List<PickItem>>, private val onSearch: (String) -> Unit) : IosScreen() {

    fun search(text: String) = onSearch(text)

    override val controller: UIViewController = content(sheet = true) {
        val items by remember { rows }.collectAsState(null)
        items?.let { PickList(link, it, "Ничего не найдено") }
    }
}
