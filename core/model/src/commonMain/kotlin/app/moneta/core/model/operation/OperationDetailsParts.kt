package app.moneta.core.model.operation

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.payee.PayeeId

/** The category an operation is filed under; for a given debt it is the envelope the money came from. */
fun OperationDetails.categoryId(): CategoryId? = when (this) {
    is OperationDetails.Expense -> categoryId
    is OperationDetails.Income -> categoryId
    is OperationDetails.Transfer -> categoryId
    is OperationDetails.Debt -> categoryId
}

/** Every account the operation touches: both ends of a transfer, the single account otherwise. */
fun OperationDetails.accountIds(): List<AccountId> = when (this) {
    is OperationDetails.Expense -> listOf(accountId)
    is OperationDetails.Income -> listOf(accountId)
    is OperationDetails.Transfer -> listOf(fromAccountId, toAccountId)
    is OperationDetails.Debt -> listOf(accountId)
}

/** The account the operation is listed under: the source of a transfer, the single account otherwise. */
fun OperationDetails.primaryAccountId(): AccountId = when (this) {
    is OperationDetails.Expense -> accountId
    is OperationDetails.Income -> accountId
    is OperationDetails.Transfer -> fromAccountId
    is OperationDetails.Debt -> accountId
}

/** The payee of an expense or income, the counterparty of a debt, nothing for a transfer. */
fun OperationDetails.payeeId(): PayeeId? = when (this) {
    is OperationDetails.Expense -> payeeId
    is OperationDetails.Income -> payeeId
    is OperationDetails.Transfer -> null
    is OperationDetails.Debt -> counterpartyId
}
