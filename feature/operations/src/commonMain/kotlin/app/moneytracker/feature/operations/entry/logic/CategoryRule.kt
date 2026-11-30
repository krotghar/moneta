package app.moneytracker.feature.operations.entry.logic

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryKind

internal enum class EntryKind { Expense, Income, Transfer }

/** Which category the entry offers: P6 / P10 of the product rules. */
internal enum class CategoryMode { Expense, Income, TransferOptional, None }

internal object CategoryRule {

    /**
     * A transfer from a budget account to an off-budget one is a budget expense and may carry a category (P6,
     * «Без категории» by default); every other transfer, including off-budget → budget (P10), has none.
     */
    fun modeFor(kind: EntryKind, from: Account?, to: Account?): CategoryMode = when (kind) {
        EntryKind.Expense -> CategoryMode.Expense
        EntryKind.Income -> CategoryMode.Income
        EntryKind.Transfer ->
            if (from != null && to != null && from.inBudget && !to.inBudget) CategoryMode.TransferOptional else CategoryMode.None
    }

    fun allowedKinds(mode: CategoryMode): Set<CategoryKind> = when (mode) {
        CategoryMode.Expense, CategoryMode.TransferOptional -> setOf(CategoryKind.EXPENSE, CategoryKind.BOTH)
        CategoryMode.Income -> setOf(CategoryKind.INCOME, CategoryKind.BOTH)
        CategoryMode.None -> emptySet()
    }

    fun allows(mode: CategoryMode, category: Category): Boolean = category.kind in allowedKinds(mode)
}
