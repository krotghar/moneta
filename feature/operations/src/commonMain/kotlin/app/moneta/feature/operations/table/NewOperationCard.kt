package app.moneta.feature.operations.table

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.navigation.Navigator
import app.moneta.feature.operations.entry.EntryScreen
import app.moneta.feature.operations.entry.EntryTarget
import app.moneta.feature.operations.entry.EntryViewModel
import app.moneta.feature.operations.entry.debt.DebtEntryCard
import app.moneta.feature.operations.entry.debt.DebtPrefill
import app.moneta.feature.operations.entry.debt.DebtTyped
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.CategoryRule
import app.moneta.feature.operations.entry.logic.EntryDraft
import app.moneta.feature.operations.entry.logic.EntryKind
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** Lives with the card, as the drafts of its two forms do. */
internal class NewOperationState : ViewModel() {
    /** What the debt form has gone on with; `null` — the other kinds are open. */
    var debt by mutableStateOf<DebtPrefill?>(null)

    var debtSeen = false
}

/** «Новая операция»: one form for every kind. A debt has a form of its own under the same switch, and both keep what is typed. */
@Composable
internal fun NewOperationCard(host: TableHost, navigator: Navigator, onClose: () -> Unit) {
    val state = viewModel<NewOperationState>(factory = viewModelFactory { initializer { NewOperationState() } })
    val entry = koinViewModel<EntryViewModel> { parametersOf(EntryTarget.New, host.edits.forms) }
    val debt = state.debt
    if (debt == null) {
        EntryScreen(navigator, EntryTarget.New, journal = host.edits.forms, onClose = onClose, asked = host.formAsked, onDebt = {
            entry.typed?.let {
                state.debt = it.toDebt(host.base, withAccount = state.debtSeen || entry.accountChosen)
                state.debtSeen = true
            }
        })
    } else {
        DebtEntryCard(payeeId = null, kind = null, onClose = onClose, onSaved = { host.card.replace(null) }, prefill = debt, asked = host.formAsked) { kind, typed ->
            entry.goOn(kind, typed, debt)
            state.debt = null
        }
    }
}

private fun EntryViewModel.goOn(kind: EntryKind, typed: DebtTyped, before: DebtPrefill) {
    val amount = typed.currency?.takeIf { typed.amount != before.amount }
        ?.let { AmountExpression.parse(typed.amount, CurrencyMinorUnits.of(it), it) }
    goOn(kind, typed.date, typed.accountId, amount)
}

/** The debt is in the currency of the account: of a purchase in another one it takes what the account pays. */
private fun EntryDraft.toDebt(base: TableBase?, withAccount: Boolean) = DebtPrefill(
    amount = (if (currency == null) amount else toAmount).raw,
    date = date,
    accountId = accountId?.takeIf { withAccount }?.value?.toString(),
    person = payeeId?.let { base?.refs?.names?.payees?.get(it)?.name }.orEmpty(),
    comment = comment.trim(),
    categoryId = categoryId?.takeIf { kind == EntryKind.Expense && base?.fitsDebt(it, accountId) == true }?.value?.toString(),
)

/** A given debt on a budget account is taken from an envelope. */
internal fun TableBase.fitsDebt(id: CategoryId, accountId: AccountId?): Boolean {
    val category = refs.names.categories[id] ?: return false
    val inBudget = refs.names.accounts[accountId]?.inBudget == true
    return inBudget && !category.archived && !category.isSystem && CategoryRule.allows(CategoryMode.Expense, category)
}
