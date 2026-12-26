package app.moneta.feature.operations.table.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.CategoryRule
import app.moneta.feature.operations.entry.logic.EntryKind
import kotlinx.datetime.LocalDate

internal enum class EditField { Category, Payee, Comment, Amount, Date, Account, Tags }

internal sealed interface EditAccess {
    data object Allowed : EditAccess

    /** Only the entry form changes the field; [reason] is shown on the cell. */
    data class InForm(val reason: String) : EditAccess

    /** The operation has no such field. */
    data class None(val reason: String?) : EditAccess
}

/** Which fields of an operation may be changed one by one, without the entry form. */
internal object EditRules {

    fun access(
        operation: Operation,
        field: EditField,
        accounts: Map<AccountId, Account>,
        today: LocalDate,
        linkedToGoal: Boolean = false,
    ): EditAccess = when (field) {
        EditField.Comment, EditField.Tags -> EditAccess.Allowed
        EditField.Category -> category(operation.details, accounts)
        EditField.Payee -> payee(operation.details)
        EditField.Amount -> reconciled(operation) ?: amount(operation.details)
        EditField.Date -> reconciled(operation) ?: date(operation, today)
        EditField.Account -> reconciled(operation) ?: account(operation.details, linkedToGoal)
    }

    fun categoryMode(details: OperationDetails, accounts: Map<AccountId, Account>): CategoryMode = when (details) {
        is OperationDetails.Expense -> CategoryRule.modeFor(EntryKind.Expense, accounts[details.accountId], null)
        is OperationDetails.Income -> CategoryRule.modeFor(EntryKind.Income, accounts[details.accountId], null)
        is OperationDetails.Transfer ->
            CategoryRule.modeFor(EntryKind.Transfer, accounts[details.fromAccountId], accounts[details.toAccountId])
        is OperationDetails.Debt ->
            if (details.direction == DebtDirection.GIVEN && accounts[details.accountId]?.inBudget == true) {
                CategoryMode.TransferOptional
            } else {
                CategoryMode.None
            }
    }

    private fun category(details: OperationDetails, accounts: Map<AccountId, Account>): EditAccess =
        if (categoryMode(details, accounts) != CategoryMode.None) {
            EditAccess.Allowed
        } else {
            EditAccess.None(if (details is OperationDetails.Debt) "У этого долга нет категории" else "У этого перевода нет категории")
        }

    private fun payee(details: OperationDetails): EditAccess = when (details) {
        is OperationDetails.Expense, is OperationDetails.Income -> EditAccess.Allowed
        is OperationDetails.Transfer -> EditAccess.None("У перевода нет получателя")
        is OperationDetails.Debt -> EditAccess.InForm(DEBT)
    }

    private fun amount(details: OperationDetails): EditAccess = when {
        details.isForeign -> EditAccess.InForm(FOREIGN)
        details is OperationDetails.Transfer -> EditAccess.InForm("Сумма перевода меняется в форме")
        details is OperationDetails.Debt -> EditAccess.InForm(DEBT)
        else -> EditAccess.Allowed
    }

    private fun date(operation: Operation, today: LocalDate): EditAccess = when {
        operation.details.isForeign -> EditAccess.InForm(FOREIGN)
        operation.date > today -> EditAccess.InForm("Операция с будущей датой: дата меняется в форме")
        else -> EditAccess.Allowed
    }

    private fun account(details: OperationDetails, linkedToGoal: Boolean): EditAccess = when {
        details.isForeign -> EditAccess.InForm(FOREIGN)
        details is OperationDetails.Transfer -> EditAccess.InForm("Счета перевода меняются в форме")
        details is OperationDetails.Debt -> EditAccess.InForm(DEBT)
        linkedToGoal -> EditAccess.InForm("Операция связана с целью: счёт меняется в форме")
        else -> EditAccess.Allowed
    }

    private fun reconciled(operation: Operation): EditAccess? =
        if (operation.reconciled) EditAccess.InForm("Операция сверена: сумма, дата и счёт — в форме") else null

    private val OperationDetails.isForeign: Boolean
        get() = when (this) {
            is OperationDetails.Expense -> original != null
            is OperationDetails.Income -> original != null
            is OperationDetails.Transfer, is OperationDetails.Debt -> false
        }

    private const val DEBT = "Долг меняется в форме"
    private const val FOREIGN = "Операция в чужой валюте: сумма, дата и счёт — в форме"
}
