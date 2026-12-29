package app.moneta.feature.operations.ios

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.picker.CategoryAllViewModel
import app.moneta.feature.operations.picker.CategoryPickMode
import app.moneta.feature.operations.picker.NO_CATEGORY_TITLE
import app.moneta.feature.operations.picker.PayeePickerArgs
import app.moneta.feature.operations.picker.PayeePickerViewModel
import app.moneta.feature.operations.picker.emptyTransferTitle
import app.moneta.feature.operations.recurring.RecurringFormUiState
import app.moneta.feature.operations.recurring.RecurringFormViewModel
import app.moneta.feature.operations.recurring.RuleField
import app.moneta.feature.operations.recurring.RuleOutcome
import app.moneta.feature.operations.recurring.logic.RuleKind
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
)

/** What the form of a rule asks of the native shell. */
interface IosRuleNavigator {
    fun showRuleBar(bar: IosRuleBar)
    fun openCategories()
    fun openPayee()
    fun openStart()
    fun openEnd()

    /** Asks before the rule is deleted. */
    fun askDelete()
    fun showMessage(text: String)
    fun close()
}

internal enum class RuleStep { Categories, Payee, Start, End, Delete }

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
        scope.launch {
            model.state.first { it is RecurringFormUiState.NotFound }
            navigator.showMessage("Правило не найдено")
            navigator.close()
        }
    }

    private fun RecurringFormUiState.Ready.bar(saving: Boolean) = IosRuleBar(
        title = if (isEdit) "Правило" else "Новое правило",
        isEdit = isEdit,
        canSave = canSave(),
        edited = dirty,
        saving = saving,
        start = IosDay(form.startDate),
        end = IosDay(form.endDate),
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

    private fun step(step: RuleStep) = when (step) {
        RuleStep.Categories -> navigator.openCategories()
        RuleStep.Payee -> navigator.openPayee()
        RuleStep.Start -> navigator.openStart()
        RuleStep.End -> navigator.openEnd()
        RuleStep.Delete -> navigator.askDelete()
    }

    /** Only an empty rule starts with the keyboard. */
    private val focuses = target is IosRuleTarget.New && target.loanAccountId == null

    override val controller: UIViewController = content(sheet = true) {
        val state by model.state.collectAsState()
        (state as? RecurringFormUiState.Ready)?.let { RuleForm(link, it, model, focuses, ::step) }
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
