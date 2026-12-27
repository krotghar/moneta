package app.moneta.feature.operations.table.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.primaryAccountId
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.CategoryRule

/** Why a category or an account cannot be written to an operation. */
internal enum class TargetProblem {
    /** Deleted: whatever was asked with it is off. */
    Gone,
    Archived,

    /** Of the wrong kind for the operation: an income category for an expense, an account of another currency. */
    Unsuitable,
}

internal object Targets {

    fun category(operation: Operation, id: CategoryId?, categories: List<Category>, accounts: Map<AccountId, Account>): TargetProblem? {
        if (id == null) return null
        val category = categories.firstOrNull { it.id == id } ?: return TargetProblem.Gone
        return when {
            category.archived || category.isSystem -> TargetProblem.Archived
            !suits(category, EditRules.categoryMode(operation.details, accounts)) -> TargetProblem.Unsuitable
            else -> null
        }
    }

    fun account(operation: Operation, id: AccountId, accounts: Map<AccountId, Account>): TargetProblem? {
        val target = accounts[id] ?: return TargetProblem.Gone
        return when {
            target.archived -> TargetProblem.Archived
            target.currency != accounts[operation.details.primaryAccountId()]?.currency -> TargetProblem.Unsuitable
            else -> null
        }
    }

    /** An income may also take an expense category: a refund. */
    private fun suits(category: Category, mode: CategoryMode): Boolean =
        CategoryRule.allows(mode, category) || (mode == CategoryMode.Income && category.kind == CategoryKind.EXPENSE)
}
