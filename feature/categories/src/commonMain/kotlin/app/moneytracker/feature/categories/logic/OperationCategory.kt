package app.moneytracker.feature.categories.logic

import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.operation.OperationDetails

/** The category an operation is filed under; a debt has none. */
internal fun OperationDetails.categoryId(): CategoryId? = when (this) {
    is OperationDetails.Expense -> categoryId
    is OperationDetails.Income -> categoryId
    is OperationDetails.Transfer -> categoryId
    is OperationDetails.Debt -> null
}
