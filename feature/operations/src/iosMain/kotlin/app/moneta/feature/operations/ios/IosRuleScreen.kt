package app.moneta.feature.operations.ios

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosKeypad
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.feature.operations.entry.BalanceUi
import app.moneta.feature.operations.entry.logic.AmountResult
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.picker.CategoryAllViewModel
import app.moneta.feature.operations.picker.CategoryPickMode
import app.moneta.feature.operations.picker.NO_CATEGORY_TITLE
import app.moneta.feature.operations.picker.PayeePickerArgs
import app.moneta.feature.operations.picker.PayeePickerViewModel
import app.moneta.feature.operations.picker.emptyTransferTitle
import app.moneta.feature.operations.recurring.RecurringFormUiState
import app.moneta.feature.operations.recurring.RecurringFormViewModel
import app.moneta.feature.operations.recurring.RuleAmounts
import app.moneta.feature.operations.recurring.RuleField
import app.moneta.feature.operations.recurring.RuleOutcome
import app.moneta.feature.operations.recurring.logic.RuleKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import platform.UIKit.UIViewController

/** What the sheet of a rule opens on; the ids are text. */
sealed interface IosRuleTarget {
    data class Edit(val ruleId: String) : IosRuleTarget

    /** An empty rule, or the payment of a loan. */
    data class New(val loanAccountId: String?) : IosRuleTarget

    /** «Сделать регулярной»: filled from an operation; the period is the one of the detector. */
    data class FromOperation(val operationId: String, val unit: IosRuleUnit, val step: Int) : IosRuleTarget
}

enum class IosRuleUnit { Day, Week, Month, Year }

/** The state of the native bar of the sheet. */
data class IosRuleBar(
    val title: String,
    val isEdit: Boolean,
    val canSave: Boolean,
    val edited: Boolean,
    val saving: Boolean,
    val start: IosDay,
    val end: IosDay,
    /** «Аренда · сумма», the title of the sheet of an amount. */
    val amountTitle: String,
)

/** What the form of a rule asks of the native shell. */
interface IosRuleNavigator {
    fun showRuleBar(bar: IosRuleBar)
    fun openCategories()
    fun openPayee()
    fun openStart()
    fun openEnd()

    /** Opens and closes the sheet of an amount. */
    fun openAmount()
    fun closeAmount()
    fun showMessage(text: String)
    fun close()
}

internal enum class RuleStep { Amount, ToAmount, Categories, Payee, Start, End, Delete }

/** The sheet of a recurring rule for the native shell. */
class IosRuleScreen(private val koin: Koin, target: IosRuleTarget, private val navigator: IosRuleNavigator) : IosScreen() {
    private val model: RecurringFormViewModel = keep("rule", koin.get { parametersOf(target.route()) })
    private val ready: RecurringFormUiState.Ready? get() = model.state.value as? RecurringFormUiState.Ready

    init {
        scope.launch { model.messages.collect(navigator::showMessage) }
        scope.launch {
            combine(model.state, model.saving) { state, saving -> (state as? RecurringFormUiState.Ready)?.bar(saving) }
                .distinctUntilChanged().collect { bar -> bar?.let(navigator::showRuleBar) }
        }
        // Only an empty rule starts with its amount.
        if (target is IosRuleTarget.New && target.loanAccountId == null) {
            scope.launch {
                model.state.first { it is RecurringFormUiState.Ready }
                openAmount(AmountSlot.From)
            }
        }
        scope.launch {
            model.state.first { it is RecurringFormUiState.NotFound }
            navigator.showMessage("Правило не найдено")
            navigator.close()
        }
    }

    private fun RecurringFormUiState.Ready.bar(saving: Boolean) = IosRuleBar(
        title = title,
        isEdit = isEdit,
        canSave = canSave(),
        edited = dirty,
        saving = saving,
        start = IosDay(form.startDate),
        end = IosDay(form.endDate),
        amountTitle = "$title · сумма",
    )

    /** The answer closes the sheet only when the rule is written. */
    fun save() = model.submit { outcome ->
        when (outcome) {
            is RuleOutcome.Saved -> {
                Haptics.success()
                navigator.close()
            }
            is RuleOutcome.Invalid -> navigator.showMessage(outcome.text)
            is RuleOutcome.Failed -> navigator.showMessage(outcome.text)
        }
    }

    fun delete() = model.remove { error -> if (error == null) navigator.close() else navigator.showMessage(error) }

    fun setStart(year: Int, month: Int, day: Int) = model.setStartDate(LocalDate(year, month, day))

    fun setEnd(year: Int, month: Int, day: Int) = model.setEndDate(LocalDate(year, month, day))

    /** The amounts to go back to unless the sheet ends with ✓; `null` — kept. */
    private val opened = MutableStateFlow<RuleAmounts?>(null)

    private fun openAmount(slot: AmountSlot) {
        opened.value = model.amounts()
        model.focus(slot)
        navigator.openAmount()
    }

    private fun keepAmount() {
        opened.value = null
        navigator.closeAmount()
    }

    /** The sheet of the amount is gone: by ✓, ✕ or a swipe. */
    fun amountClosed() {
        opened.value?.let(model::putBack)
        opened.value = null
        model.closeKeypad()
    }

    private fun step(step: RuleStep) = when (step) {
        RuleStep.Amount -> openAmount(AmountSlot.From)
        RuleStep.ToAmount -> openAmount(AmountSlot.To)
        RuleStep.Categories -> navigator.openCategories()
        RuleStep.Payee -> navigator.openPayee()
        RuleStep.Start -> navigator.openStart()
        RuleStep.End -> navigator.openEnd()
        RuleStep.Delete -> delete()
    }

    override val controller: UIViewController = content(sheet = true) {
        val state by model.state.collectAsState()
        (state as? RecurringFormUiState.Ready)?.let { RuleForm(link, it, model, ::step) }
    }

    val amount: UIViewController = content(sheet = true) {
        val state by model.state.collectAsState()
        val kept by opened.collectAsState()
        (state as? RecurringFormUiState.Ready)?.let { ready -> RuleAmount(ready, kept, model) }
    }

    val amountKeypad: UIViewController = content(sheet = true) {
        val state by model.state.collectAsState()
        val ready = state as? RecurringFormUiState.Ready
        // At the bottom of its view: the keys move with its height, see `KeypadView`.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            IosKeypad(
                onKey = model::onKey,
                onDone = ::keepAmount,
                onClear = model::clearAmount,
                doneEnabled = ready?.amountReady() == true,
                doneLabel = "Готово",
                doneSaves = false,
            )
        }
    }

    /** Set by the native side while a list is open: a choice goes back to the form. */
    var onPicked: () -> Unit = {}

    private fun picked(choice: () -> Unit) {
        choice()
        Haptics.selection()
        onPicked()
    }

    fun categories(): IosPickScreen {
        val mode = when (ready?.run { form.categoryMode(data.accounts) }) {
            CategoryMode.Income -> CategoryPickMode.Income
            CategoryMode.TransferOptional -> CategoryPickMode.TransferOptional
            else -> CategoryPickMode.Expense
        }
        val all = keep("categories", koin.get<CategoryAllViewModel> { parametersOf(mode) })
        val chosen = ready?.form?.categoryId
        val none = ready?.noCategory ?: NO_CATEGORY_TITLE
        val pick = { id: CategoryId? -> picked { model.selectCategory(id) } }
        val rows = combine(all.state, envelopesLeft(koin)) { list, left ->
            val items = list.items(left, chosen, pick)
            if (list.query.isBlank()) noneRow(none, chosen == null) { pick(null) } + items else items
        }
        return IosPickScreen(rows, all::setQuery)
    }

    fun payees(): IosPickScreen {
        val form = ready?.form
        val kind = if (form?.kind == RuleKind.Income) OperationKind.INCOME else OperationKind.EXPENSE
        val payees = keep("payees", koin.get<PayeePickerViewModel> { parametersOf(PayeePickerArgs(kind, form?.categoryId)) })
        val rows = payees.state.map { list ->
            payeeItems(payees, list, form?.payeeId != null, scope) { chosen -> picked { if (chosen == null) model.clearPayee() else model.applyPayee(chosen) } }
        }
        return IosPickScreen(rows, payees::setQuery)
    }
}

private fun IosRuleTarget.route() = when (this) {
    is IosRuleTarget.Edit -> RecurringFormRoute(recurringId = ruleId)
    is IosRuleTarget.New -> RecurringFormRoute(loanAccountId = loanAccountId)
    is IosRuleTarget.FromOperation -> RecurringFormRoute(fromOperationId = operationId, unit = PeriodUnit.entries[unit.ordinal].name, step = step)
}

private fun RecurringFormUiState.Ready.canSave(): Boolean {
    fun filled(field: RuleField) = typed[field]?.let { it.valid && it.text.isNotBlank() } ?: text(field).isNotEmpty()
    val transfer = form.kind == RuleKind.Transfer
    return filled(RuleField.Amount) && (!isFx() || filled(RuleField.ToAmount)) && form.accountId != null && (!transfer || form.toAccountId != null)
}

/** A transfer without an envelope may take free money. */
internal val RecurringFormUiState.Ready.noCategory: String
    get() = if (form.categoryMode(data.accounts) == CategoryMode.TransferOptional) emptyTransferTitle(data.accounts.firstOrNull { it.id == form.toAccountId }) else NO_CATEGORY_TITLE

/** A transfer between currencies has two amounts. */
internal fun RecurringFormUiState.Ready.isFx(): Boolean {
    val from = data.accounts.firstOrNull { it.id == form.accountId }?.currency
    val to = data.accounts.firstOrNull { it.id == form.toAccountId }?.currency
    return form.kind == RuleKind.Transfer && from != null && to != null && from != to
}

/** The card of the amount the keypad types into, over the keypad. */
@Composable
private fun RuleAmount(state: RecurringFormUiState.Ready, opened: RuleAmounts?, model: RecurringFormViewModel) {
    val slot = if (state.isFx()) state.form.focused else AmountSlot.From
    val field = state.amountField(slot)
    val was = if (state.isEdit) opened?.let { state.was(it, slot) } else null
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        CardsColumn {
            AmountCard(field, focused = true, size = 38f, balance = was?.let { BalanceUi(it, negative = false) }, onPlace = { _, at -> model.placeCaret(slot, at) }) {
                Currency(field)
            }
        }
    }
}

/** ✓ of the sheet: the amount reads as a positive one. */
internal fun RecurringFormUiState.Ready.amountReady(): Boolean {
    val field = amountField(if (isFx()) form.focused else AmountSlot.From)
    return typedAmount(field.value, field.code).ready
}

/** «было 220 000 ֏»: the amount the sheet opened with; `null` — it was not entered. */
internal fun RecurringFormUiState.Ready.was(opened: RuleAmounts, slot: AmountSlot): String? {
    val code = amountField(slot).code ?: return null
    val amount = if (slot == AmountSlot.From) opened.amount else opened.toAmount
    val minor = (amount.evaluate(CurrencyMinorUnits.of(code)) as? AmountResult.Value)?.minor ?: return null
    return "было ${formatAmount(minor, code, AmountSign.None)}"
}
