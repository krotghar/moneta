package app.moneta.feature.operations.ios

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.ViewModelStore
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IOS_KEYPAD_HEIGHT
import app.moneta.core.designsystem.ios.IosKeypad
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.sfSymbolOf
import app.moneta.core.model.account.Account
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.feature.operations.entry.EntryTarget
import app.moneta.feature.operations.entry.EntryUiState
import app.moneta.feature.operations.entry.EntryViewModel
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.EntryDraft
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.picker.CategoryAllViewModel
import app.moneta.feature.operations.picker.CategoryPickMode
import app.moneta.feature.operations.picker.PayeePickerArgs
import app.moneta.feature.operations.picker.PayeePickerViewModel
import app.moneta.feature.operations.picker.TagPickerViewModel
import app.moneta.feature.operations.picker.logic.CategoryNode
import app.moneta.feature.operations.table.OperationEdits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import platform.UIKit.UIViewController
import kotlin.uuid.Uuid

/** What the entry sheet opens on, by the ids the native shell can keep. */
sealed interface IosEntryTarget {
    data object New : IosEntryTarget
    data class Edit(val operationId: String) : IosEntryTarget
    data class Repeat(val operationId: String) : IosEntryTarget
    data class Post(val ruleId: String, val date: String) : IosEntryTarget
}

/** The state of the native bar of the sheet. */
class IosEntryBar(
    val title: String,
    val dateLabel: String,
    val year: Int,
    val month: Int,
    val day: Int,
    val isEdit: Boolean,
    val canSave: Boolean,
    val keypadVisible: Boolean,
    /** Something typed would be lost: the sheet asks before it closes. */
    val edited: Boolean,
    /** A write is under way: the sheet must stay until it ends. */
    val saving: Boolean,
)

/** What the entry asks of the native shell. */
interface IosEntryNavigator {
    fun showBar(bar: IosEntryBar)
    fun openDate()
    fun openCategories()
    fun openPayee()
    fun openTags()
    fun showMessage(text: String)

    /** Saved or deleted, or there is nothing to show. */
    fun close()
}

/** The entry sheet for the native shell: the form, the keypad under it and the lists it opens, over one model. */
@OptIn(ExperimentalComposeUiApi::class)
class IosEntryScreen(private val koin: Koin, private val target: IosEntryTarget, private val navigator: IosEntryNavigator) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val store = ViewModelStore()
    private val model = MutableStateFlow<EntryViewModel?>(null)
    private val edits: OperationEdits = koin.get()

    /** The last save was answered with a message. */
    private var refused = false

    val link = ScrollLink()

    /** In points, without the home indicator. */
    val keypadHeight: Double = IOS_KEYPAD_HEIGHT

    init {
        scope.launch {
            val opened = entryTarget() ?: return@launch navigator.close()
            val entry = koin.get<EntryViewModel> { parametersOf(opened, edits.forms) }
            store.put("entry", entry)
            model.value = entry
            launch {
                entry.messages.collect {
                    refused = true
                    navigator.showMessage(it)
                }
            }
            launch {
                entry.closed.collect {
                    if (!refused) Haptics.success()
                    navigator.close()
                }
            }
            launch {
                val gone = entry.state.first { it is EntryUiState.NotFound || it is EntryUiState.Debt }
                navigator.showMessage(if (gone is EntryUiState.Debt) "Долги в пробе не открываются" else "Операция не найдена")
                navigator.close()
            }
            combine(entry.state, entry.edited, entry.saving, ::bar).collect { bar -> bar?.let(navigator::showBar) }
        }
    }

    private suspend fun entryTarget(): EntryTarget? = when (target) {
        IosEntryTarget.New -> EntryTarget.New
        is IosEntryTarget.Edit -> EntryTarget.Edit(operationId(target.operationId))
        is IosEntryTarget.Post -> EntryTarget.Post(RecurringOperationId(Uuid.parse(target.ruleId)), LocalDate.parse(target.date))
        is IosEntryTarget.Repeat -> {
            val operation = koin.get<OperationRepository>().observeOperation(operationId(target.operationId)).first()
            val accounts = koin.get<AccountRepository>().observeAccounts(includeArchived = true).first()
            val today = koin.get<TodaySource>().observeToday().first()
            operation?.let { EntryDraft.fromOperation(it, accounts) }?.let { EntryTarget.Drafted(it.repeated(today, accounts)) }
        }
    }

    private fun bar(state: EntryUiState, edited: Boolean, saving: Boolean): IosEntryBar? {
        val ready = state as? EntryUiState.Ready ?: return null
        return IosEntryBar(
            title = ready.title,
            dateLabel = ready.dateChip,
            year = ready.date.year,
            month = ready.date.month.ordinal + 1,
            day = ready.date.day,
            isEdit = ready.isEdit,
            canSave = ready.canSave,
            keypadVisible = ready.keypadVisible,
            edited = edited,
            saving = saving,
        )
    }

    fun save() {
        refused = false
        model.value?.save()
    }

    /** «Сегодня» of the calendar: the day of the family, not of the phone. */
    fun setToday() {
        scope.launch { model.value?.setDate(koin.get<TodaySource>().observeToday().first()) }
    }

    fun setDate(year: Int, month: Int, day: Int) {
        model.value?.setDate(LocalDate(year, month, day))
    }

    fun dispose() {
        scope.cancel()
        store.clear()
    }

    private fun step(step: EntryStep) = when (step) {
        EntryStep.Date -> navigator.openDate()
        EntryStep.Categories -> navigator.openCategories()
        EntryStep.Payee -> navigator.openPayee()
        EntryStep.Tags -> navigator.openTags()
    }

    val form: UIViewController = ComposeUIViewController(configure = { opaque = false; onFocusBehavior = OnFocusBehavior.DoNothing }) {
        val entry by model.collectAsState()
        val shown = entry ?: return@ComposeUIViewController
        val state by shown.state.collectAsState()
        IosTheme(sheet = true) { (state as? EntryUiState.Ready)?.let { EntryForm(link, it, shown, ::step, shown::delete) } }
    }

    val keypad: UIViewController = ComposeUIViewController(configure = { opaque = false; onFocusBehavior = OnFocusBehavior.DoNothing }) {
        val entry by model.collectAsState()
        val shown = entry
        val state = shown?.state?.collectAsState()?.value as? EntryUiState.Ready
        IosTheme(sheet = true) {
            IosKeypad(
                onKey = { shown?.onKey(it) },
                onDone = ::save,
                onClear = { shown?.clearAmount() },
                doneEnabled = state?.canSave == true,
                doneLabel = if (state?.post != null) "Провести" else "Записать",
            )
        }
    }

    fun categories(): IosPickScreen {
        val ready = model.value?.state?.value as? EntryUiState.Ready
        val mode = when (ready?.categoryMode) {
            CategoryMode.Income -> CategoryPickMode.Income
            CategoryMode.TransferOptional -> CategoryPickMode.TransferOptional
            else -> CategoryPickMode.Expense
        }
        val all = koin.get<CategoryAllViewModel> { parametersOf(mode) }.also { store.put("categories", it) }
        val rows = combine(all.state, requireNotNull(model.value).state) { list, entry ->
            val now = entry as? EntryUiState.Ready
            (list.nodes + list.refundNodes).flatMap { node -> node.rows(now) }
        }
        return IosPickScreen(rows, all::setQuery)
    }

    private fun CategoryNode.rows(entry: EntryUiState.Ready?): List<PickItem> {
        val members = if (children.isEmpty()) listOf(parent) else children + parent
        return listOf(PickItem.Header("group-${parent.id.value}", parent.name)) + members.mapIndexed { index, category ->
            categoryRow(category, this, entry, RowPlace.of(index, members.size))
        }
    }

    private fun categoryRow(category: Category, node: CategoryNode, entry: EntryUiState.Ready?, place: RowPlace): PickItem {
        val visual = node.visuals.getValue(category.id)
        val left = entry?.envelopes?.get(category.id.value.toString())
        return PickItem.Row(
            key = category.id.value.toString(),
            title = category.name,
            place = place,
            symbol = sfSymbolOf(visual.icon),
            color = visual.color,
            value = left?.let { formatAmount(it, AmountSign.Auto) }.orEmpty(),
            negative = left != null && left.amountMinor < 0,
            checked = entry?.selectedCategoryId == category.id,
        ) { pick { it.selectCategory(category.id) } }
    }

    fun payees(): IosPickScreen {
        val ready = model.value?.state?.value as? EntryUiState.Ready
        val kind = if (ready?.kind == EntryKind.Income) OperationKind.INCOME else OperationKind.EXPENSE
        val payees = koin.get<PayeePickerViewModel> { parametersOf(PayeePickerArgs(kind, ready?.selectedCategoryId)) }.also { store.put("payees", it) }
        val rows = payees.state.map { list ->
            val create = list.createName?.let { name ->
                listOf(
                    PickItem.Row("create", "Добавить «$name»", RowPlace.Single, accent = true) {
                        scope.launch { payees.create(name)?.let { made -> pick { it.applyPayee(made) } } }
                    },
                    PickItem.Gap("gap"),
                )
            }.orEmpty()
            create + list.items.mapIndexed { index, item ->
                val visual = item.categoryVisual
                PickItem.Row(
                    key = item.id.value.toString(),
                    title = item.name,
                    place = RowPlace.of(index, list.items.size),
                    symbol = visual?.let { sfSymbolOf(it.icon) } ?: "storefront.fill",
                    color = visual?.color ?: app.moneta.core.designsystem.theme.CategoryColor.Graphite,
                ) { pick { it.applyPayee(payees.pickOf(item)) } }
            }
        }
        return IosPickScreen(rows, payees::setQuery)
    }

    fun tags(): IosPickScreen {
        val ready = model.value?.state?.value as? EntryUiState.Ready
        val tags = koin.get<TagPickerViewModel> { parametersOf(ready?.tagIds.orEmpty()) }.also { store.put("tags", it) }
        tags.onChange = { model.value?.setTags(it) }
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

    private fun pick(choice: (EntryViewModel) -> Unit) {
        model.value?.let(choice)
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

private val EntryUiState.Ready.canSave: Boolean
    get() {
        val first = foreign?.original ?: from
        return fromAccounts.any { it.selected } && typedAmount(first.value, first.code).ready
    }

/** A list pushed over the form: its rows and the search of the native bar. */
@OptIn(ExperimentalComposeUiApi::class)
class IosPickScreen internal constructor(rows: Flow<List<PickItem>>, private val onSearch: (String) -> Unit) {
    val link = ScrollLink()

    fun search(text: String) = onSearch(text)

    val controller: UIViewController = ComposeUIViewController(configure = { opaque = false }) {
        val items by remember { rows }.collectAsState(null)
        IosTheme(sheet = true) { items?.let { PickList(link, it, "Ничего не найдено") } }
    }
}
