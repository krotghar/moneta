package app.moneta.feature.operations.table.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.primaryAccountId
import kotlinx.datetime.LocalDate

/** Why an edit of several operations leaves one of them alone. */
internal enum class BulkSkip { Gone, Planned, Reconciled, Transfer, Debt, Income, Foreign, OtherCurrency, Future, Goal, NoField }

internal class BulkContext(
    val accounts: Map<AccountId, Account>,
    val categories: Map<CategoryId, Category>,
    val uncategorized: Set<OperationId>,
    val goalOperations: Set<OperationId>,
    val today: LocalDate,
    /** Only incomes are selected: then the user means them. */
    val incomeOnly: Boolean,
)

/** [EditRules], and what one edit of many must not do on top of them. */
internal object BulkRules {

    /** `null` — [operation] takes [edit]; of several reasons the first of them by this order. */
    fun skip(operation: Operation, edit: FieldEdit, context: BulkContext): BulkSkip? {
        val access = EditRules.access(operation, edit.field, context.accounts, context.today, operation.id in context.goalOperations)
        return when (edit) {
            is FieldEdit.SetTag -> null
            is FieldEdit.SetDate -> when {
                operation.reconciled -> BulkSkip.Reconciled
                operation.details.isForeign -> BulkSkip.Foreign
                operation.date > context.today -> BulkSkip.Future
                else -> null
            }
            is FieldEdit.SetAccount -> account(operation, edit.id, access, context)
            is FieldEdit.SetCategory -> category(operation, edit.id, access, context)
            is FieldEdit.SetPayee, is FieldEdit.SetComment, is FieldEdit.SetAmount -> error("Not an edit of several operations: $edit")
        }
    }

    private fun account(operation: Operation, id: AccountId, access: EditAccess, context: BulkContext): BulkSkip? = when {
        operation.reconciled -> BulkSkip.Reconciled
        operation.details is OperationDetails.Transfer -> BulkSkip.Transfer
        operation.details is OperationDetails.Debt -> BulkSkip.Debt
        operation.details.isForeign -> BulkSkip.Foreign
        context.accounts[id]?.currency != context.accounts[operation.details.primaryAccountId()]?.currency -> BulkSkip.OtherCurrency
        operation.id in context.goalOperations -> BulkSkip.Goal
        access != EditAccess.Allowed -> BulkSkip.NoField
        else -> null
    }

    private fun category(operation: Operation, id: CategoryId?, access: EditAccess, context: BulkContext): BulkSkip? {
        // A category takes the money from its envelope instead of the free money: only where the program asks for one.
        val asked = operation.id in context.uncategorized && operation.details.categoryId() == null
        return when {
            operation.details is OperationDetails.Transfer && !asked -> BulkSkip.Transfer
            operation.details is OperationDetails.Debt && !asked -> BulkSkip.Debt
            operation.details is OperationDetails.Income && !context.incomeOnly -> BulkSkip.Income
            access != EditAccess.Allowed -> BulkSkip.NoField
            Targets.category(operation, id, context.categories.values.toList(), context.accounts) == TargetProblem.Unsuitable -> BulkSkip.NoField
            else -> null
        }
    }
}
