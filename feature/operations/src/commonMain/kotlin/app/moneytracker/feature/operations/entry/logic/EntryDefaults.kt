package app.moneytracker.feature.operations.entry.logic

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails

/** Defaults and order of the entry screen: what the user used most is offered first. */
internal object EntryDefaults {

    private val byName = compareBy<Account> { it.name.lowercase() }

    /** Account of the last created operation, else the first budget account by name, else the first one. */
    fun defaultAccount(accounts: List<Account>, operations: List<Operation>): Account? {
        val active = accounts.filter { !it.archived }
        val lastId = operations.maxByOrNull { it.meta.createdAt }?.let { primaryAccountId(it.details) }
        return active.firstOrNull { it.id == lastId }
            ?: active.filter { it.inBudget }.minWithOrNull(byName)
            ?: active.minWithOrNull(byName)
    }

    /** Not archived accounts (and the archived ones in [keep]) by usage count, then by name. */
    fun orderedAccounts(accounts: List<Account>, operations: List<Operation>, keep: Set<AccountId>): List<Account> {
        val usage = operations.flatMap { accountIds(it.details) }.groupingBy { it }.eachCount()
        return accounts
            .filter { !it.archived || it.id in keep }
            .sortedWith(compareByDescending<Account> { usage[it.id] ?: 0 }.then(byName))
    }

    /** Categories of the allowed kinds, without the system one and archived ones, by usage count, then by name. */
    fun rankCategories(
        categories: List<Category>,
        operations: List<Operation>,
        allowedKinds: Set<CategoryKind>,
    ): List<Category> {
        val usage = operations.mapNotNull { categoryIdOf(it.details) }.groupingBy { it }.eachCount()
        return categories
            .filter { !it.isSystem && !it.archived && it.kind in allowedKinds }
            .sortedWith(compareByDescending<Category> { usage[it.id] ?: 0 }.thenBy { it.name.lowercase() })
    }

    /** The most used category; a transfer has none by default («Без категории»). */
    fun defaultCategory(categories: List<Category>, operations: List<Operation>, mode: CategoryMode): CategoryId? = when (mode) {
        CategoryMode.Expense, CategoryMode.Income ->
            rankCategories(categories, operations, CategoryRule.allowedKinds(mode)).firstOrNull()?.id
        CategoryMode.TransferOptional, CategoryMode.None -> null
    }

    /** The most frequent destination of transfers from [from], else the first other account. */
    fun defaultTransferTarget(from: Account, accounts: List<Account>, operations: List<Operation>): Account? {
        val candidates = accounts.filter { !it.archived && it.id != from.id }
        val usage = operations
            .mapNotNull { (it.details as? OperationDetails.Transfer)?.takeIf { transfer -> transfer.fromAccountId == from.id } }
            .groupingBy { it.toAccountId }
            .eachCount()
        return candidates.sortedWith(compareByDescending<Account> { usage[it.id] ?: 0 }.then(byName)).firstOrNull()
    }

    private fun primaryAccountId(details: OperationDetails): AccountId = when (details) {
        is OperationDetails.Expense -> details.accountId
        is OperationDetails.Income -> details.accountId
        is OperationDetails.Transfer -> details.fromAccountId
        is OperationDetails.Debt -> details.accountId
    }

    private fun accountIds(details: OperationDetails): List<AccountId> = when (details) {
        is OperationDetails.Transfer -> listOf(details.fromAccountId, details.toAccountId)
        else -> listOf(primaryAccountId(details))
    }

    private fun categoryIdOf(details: OperationDetails): CategoryId? = when (details) {
        is OperationDetails.Expense -> details.categoryId
        is OperationDetails.Income -> details.categoryId
        is OperationDetails.Transfer -> details.categoryId
        is OperationDetails.Debt -> null
    }
}
