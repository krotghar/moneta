package app.moneta.core.designsystem.mapping

import app.moneta.core.designsystem.text.Words
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.PayeeId

/**
 * Name of a recurring rule wherever it is listed: the category path, else the comment, else the payee; a transfer is
 * `Карта → Вклад`, a debt `Долг · Арам`. [withGroup] — `false` names a subcategory without its group.
 */
fun recurringTitle(
    details: OperationDetails,
    comment: String?,
    categories: Map<CategoryId, Category>,
    payeeName: (PayeeId) -> String?,
    withGroup: Boolean = true,
    accountName: (AccountId) -> String,
): String = when (details) {
    is OperationDetails.Expense -> categoryOrFallback(details.categoryId, comment, details.payeeId, categories, payeeName, withGroup)
    is OperationDetails.Income -> categoryOrFallback(details.categoryId, comment, details.payeeId, categories, payeeName, withGroup)
    is OperationDetails.Transfer -> "${accountName(details.fromAccountId)} → ${accountName(details.toAccountId)}"
    is OperationDetails.Debt -> payeeName(details.counterpartyId)?.let { "Долг · $it" } ?: "Долг"
}

private fun categoryOrFallback(
    categoryId: CategoryId?,
    comment: String?,
    payeeId: PayeeId?,
    categories: Map<CategoryId, Category>,
    payeeName: (PayeeId) -> String?,
    withGroup: Boolean,
): String {
    val category = categoryId?.let(categories::get)
    if (category != null) return if (withGroup) categoryPath(category, categories) else category.name
    return comment?.takeIf { it.isNotBlank() } ?: payeeId?.let(payeeName) ?: Words.NO_CATEGORY
}
