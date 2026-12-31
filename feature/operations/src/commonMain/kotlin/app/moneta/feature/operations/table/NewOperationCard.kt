package app.moneta.feature.operations.table

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.navigation.Navigator
import app.moneta.feature.operations.entry.EntryScreen
import app.moneta.feature.operations.entry.EntryTarget
import app.moneta.feature.operations.entry.EntryViewModel
import app.moneta.feature.operations.entry.debt.DebtEntryCard
import app.moneta.feature.operations.entry.debt.DebtPrefill
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.CategoryRule
import app.moneta.feature.operations.entry.logic.EntryDraft
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.table.line.LineHost
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** Lives with the card, as the drafts of its two forms do. */
internal class NewOperationState : ViewModel() {
    /** What the debt form has gone on with; `null` — the other kinds are open. */
    var debt by mutableStateOf<DebtPrefill?>(null)
        private set

    /** The debt form that is out of sight has something typed. */
    var debtEdited by mutableStateOf(false)
        private set

    /** Of the debt draft: a dropped one is never opened again. */
    var draft by mutableIntStateOf(0)
        private set

    private var turn = 0
    private var last: DebtPrefill? = null

    /** The person and the envelope go to the debt only when they were changed since the last time: it may have its own by now. */
    fun toDebt(entry: EntryDraft, base: TableBase?, accountChosen: Boolean) {
        val person = entry.payeeId?.let { base?.refs?.names?.payees?.get(it)?.name }.orEmpty()
        val category = entry.categoryId?.takeIf { entry.kind == EntryKind.Expense && base?.fitsDebt(it, entry.accountId) == true }?.value?.toString()
        val before = last
        fun prefill(person: String, category: String?) = DebtPrefill(
            // The debt is in the currency of the account: of a purchase in another one it takes what the account pays.
            amount = (if (entry.currency == null) entry.amount else entry.toAmount).raw.trimEnd('+', '−', ','),
            date = entry.date,
            accountId = entry.accountId?.takeIf { before != null || accountChosen }?.value?.toString(),
            person = person,
            comment = entry.comment.trim(),
            categoryId = category,
            turn = turn,
            gonePerson = before?.person?.takeIf { entry.payeeId == null }.orEmpty(),
            goneCategoryId = before?.categoryId?.takeIf { category == null },
        )
        turn++
        last = prefill(person, category)
        debt = prefill(person.takeIf { it != before?.person }.orEmpty(), category.takeIf { it != before?.categoryId })
    }

    /** The debt was only looked at: the next new operation starts as an expense. */
    fun leaveUntouched() {
        debt = null
    }

    fun toEntry(edited: Boolean) {
        debtEdited = edited
        debt = null
    }

    fun drop() {
        debt = null
        debtEdited = false
        last = null
        draft++
    }
}

/** «Новая операция»: one form for every kind. A debt has a form of its own under the same switch, and both keep what is typed. */
@Composable
internal fun NewOperationCard(host: TableHost, lines: LineHost, navigator: Navigator, onClose: () -> Unit) {
    val state = viewModel<NewOperationState>(factory = viewModelFactory { initializer { NewOperationState() } })
    val entry = koinViewModel<EntryViewModel> { parametersOf(EntryTarget.New, host.edits.forms) }
    val entryEdited by entry.edited.collectAsState()
    val debt = state.debt
    if (debt == null) {
        EntryScreen(
            navigator, EntryTarget.New,
            onClose = onClose,
            journal = host.edits.forms,
            asked = host.formAsked,
            alsoEdited = state.debtEdited,
            onDropped = state::drop,
            onDebt = {
                val typed = entry.typed
                if (typed != null && !entry.saving.value) {
                    lines.changingForm()
                    state.toDebt(typed, host.base, entry.accountChosen)
                }
            },
        )
    } else {
        DebtEntryCard(
            payeeId = null,
            kind = null,
            onClose = {
                entry.discard()
                state.drop()
                onClose()
            },
            onSaved = { host.card.replace(null) },
            prefill = debt,
            key = "debt-${state.draft}",
            onUntouched = state::leaveUntouched,
            alsoEdited = entryEdited,
            asked = host.formAsked,
        ) { kind, typed ->
            lines.changingForm()
            entry.goOn(kind, typed.date, typed.accountId, typed.amount.takeIf { it?.raw != debt.amount }, typed.comment.takeIf { it != debt.comment })
            state.toEntry(typed.edited)
        }
    }
}

/** A given debt on a budget account is taken from an envelope. */
internal fun TableBase.fitsDebt(id: CategoryId, accountId: AccountId?): Boolean {
    val category = refs.names.categories[id] ?: return false
    val inBudget = refs.names.accounts[accountId]?.inBudget == true
    return inBudget && !category.archived && !category.isSystem && CategoryRule.allows(CategoryMode.Expense, category)
}
