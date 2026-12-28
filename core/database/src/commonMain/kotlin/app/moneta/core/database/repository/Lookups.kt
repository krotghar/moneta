package app.moneta.core.database.repository

import app.moneta.core.database.MonetaDatabase
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.tag.TagId
import app.moneta.core.database.Account as AccountRow
import app.moneta.core.database.Category as CategoryRow

internal fun MonetaDatabase.requireAccount(id: String): AccountRow =
    accountQueries.selectById(id).executeAsOneOrNull() ?: throw DomainException.AccountGone(id)

internal fun MonetaDatabase.requireCategory(id: String): CategoryRow =
    categoryQueries.selectById(id).executeAsOneOrNull() ?: throw DomainException.CategoryGone(id)

internal fun MonetaDatabase.requirePayee(id: String) {
    payeeQueries.selectById(id).executeAsOneOrNull() ?: throw DomainException.PayeeGone(id)
}

internal fun MonetaDatabase.requireTag(id: String) {
    tagQueries.selectById(id).executeAsOneOrNull() ?: throw DomainException.TagGone(id)
}

/** Names are the same regardless of case and spaces around. */
internal fun sameName(a: String, b: String): Boolean = a.trim().lowercase() == b.trim().lowercase()

/**
 * The live payee to use instead of [id] when a record that refers to it is brought back; `null` — [id] itself. A payee that
 * is gone comes back with the record, unless there is a new one of the same name by now.
 */
internal fun MonetaDatabase.payeeInsteadOf(id: String?): String? {
    if (id == null || payeeQueries.selectById(id).executeAsOneOrNull() != null) return null
    val gone = payeeQueries.selectByIdIncludingDeleted(id).executeAsOneOrNull() ?: return null
    return payeeQueries.selectAll().executeAsList().firstOrNull { sameName(it.name, gone.name) }?.id
}

/**
 * Checks that everything an operation (or a recurring operation) refers to exists and is alive. For a record that is
 * [putBack] everything (of the payee see [payeeInsteadOf]) has only to exist: it comes back with it.
 */
internal fun MonetaDatabase.validateDetails(details: OperationDetails, tagIds: Set<TagId> = emptySet(), putBack: Boolean = false) {
    val columns = details.toColumns()
    fun account(id: String) =
        if (!putBack) requireAccount(id) else accountQueries.selectByIdIncludingDeleted(id).executeAsOneOrNull() ?: throw DomainException.AccountGone(id)
    val outcome = columns.outcomeAccountId?.let(::account)
    val income = columns.incomeAccountId?.let(::account)
    columns.categoryId?.let {
        val category = if (!putBack) {
            requireCategory(it)
        } else {
            categoryQueries.selectByIdIncludingDeleted(it).executeAsOneOrNull() ?: throw DomainException.CategoryGone(it)
        }
        if (category.is_system != 0L) {
            throw DomainException.InvalidInput("Operations cannot use the system category; leave it empty")
        }
    }
    columns.payeeId?.let {
        if (!putBack) requirePayee(it) else payeeQueries.selectByIdIncludingDeleted(it).executeAsOneOrNull() ?: throw DomainException.PayeeGone(it)
    }
    tagIds.map { it.value.toString() }.forEach {
        if (!putBack) requireTag(it) else tagQueries.selectByIdIncludingDeleted(it).executeAsOneOrNull() ?: throw DomainException.TagGone(it)
    }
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
