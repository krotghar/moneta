package app.moneytracker.core.database.repository

import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.database.Account as AccountRow
import app.moneytracker.core.database.Category as CategoryRow

internal fun MoneyTrackerDatabase.requireAccount(id: String): AccountRow =
    accountQueries.selectById(id).executeAsOneOrNull() ?: throw DomainException.NotFound("Account", id)

internal fun MoneyTrackerDatabase.requireCategory(id: String): CategoryRow =
    categoryQueries.selectById(id).executeAsOneOrNull() ?: throw DomainException.NotFound("Category", id)

internal fun MoneyTrackerDatabase.requirePayee(id: String) {
    payeeQueries.selectById(id).executeAsOneOrNull() ?: throw DomainException.NotFound("Payee", id)
}

internal fun MoneyTrackerDatabase.requireTag(id: String) {
    tagQueries.selectById(id).executeAsOneOrNull() ?: throw DomainException.NotFound("Tag", id)
}

/** Checks that everything an operation (or a recurring operation) refers to exists and is alive. */
internal fun MoneyTrackerDatabase.validateDetails(details: OperationDetails, tagIds: Set<TagId> = emptySet()) {
    val columns = details.toColumns()
    val outcome = columns.outcomeAccountId?.let { requireAccount(it) }
    val income = columns.incomeAccountId?.let { requireAccount(it) }
    columns.categoryId?.let {
        if (requireCategory(it).is_system != 0L) {
            throw DomainException.InvalidInput("Operations cannot use the system category; leave it empty")
        }
    }
    columns.payeeId?.let { requirePayee(it) }
    tagIds.forEach { requireTag(it.value.toString()) }
    columns.originalCurrency?.let { originalCurrency ->
        if (originalCurrency == (outcome ?: income)?.currency) {
            throw DomainException.InvalidInput("Original amount must be in a currency other than the account's")
        }
    }
    if (outcome != null && income != null && outcome.currency == income.currency &&
        columns.outcomeAmount != columns.incomeAmount
    ) {
        throw DomainException.InvalidInput("Same-currency transfer must have equal amounts")
    }
}
