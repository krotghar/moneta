package app.moneta.core.database.repository

import app.moneta.core.database.internal.toUuid
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.PayeeId

internal data class OperationColumns(
    val kind: String,
    val outcomeAccountId: String?,
    val outcomeAmount: Long?,
    val incomeAccountId: String?,
    val incomeAmount: Long?,
    val categoryId: String?,
    val payeeId: String?,
    val originalAmount: Long? = null,
    val originalCurrency: String? = null,
    val conversionSource: String? = null,
)

internal fun OperationDetails.toColumns(): OperationColumns = when (this) {
    is OperationDetails.Expense -> OperationColumns(
        kind.name, accountId.value.toString(), amountMinor, null, null,
        categoryId?.value?.toString(), payeeId?.value?.toString(),
        original?.amountMinor, original?.currency?.value, conversionSource?.name,
    )
    is OperationDetails.Income -> OperationColumns(
        kind.name, null, null, accountId.value.toString(), amountMinor,
        categoryId?.value?.toString(), payeeId?.value?.toString(),
        original?.amountMinor, original?.currency?.value, conversionSource?.name,
    )
    is OperationDetails.Transfer -> OperationColumns(
        kind.name, fromAccountId.value.toString(), fromAmountMinor,
        toAccountId.value.toString(), toAmountMinor, categoryId?.value?.toString(), null,
    )
    is OperationDetails.Debt -> when (direction) {
        DebtDirection.GIVEN -> OperationColumns(
            kind.name, accountId.value.toString(), amountMinor, null, null,
            categoryId?.value?.toString(), counterpartyId.value.toString(),
        )
        DebtDirection.RECEIVED -> OperationColumns(
            kind.name, null, null, accountId.value.toString(), amountMinor, null, counterpartyId.value.toString(),
        )
    }
}

internal fun detailsFromColumns(
    kind: String,
    outcomeAccountId: String?,
    outcomeAmount: Long?,
    incomeAccountId: String?,
    incomeAmount: Long?,
    categoryId: String?,
    payeeId: String?,
    originalAmount: Long? = null,
    originalCurrency: String? = null,
    conversionSource: String? = null,
): OperationDetails {
    val category = categoryId?.let { CategoryId(it.toUuid()) }
    val payee = payeeId?.let { PayeeId(it.toUuid()) }
    val original = originalAmount?.let { Money(it, CurrencyCode(originalCurrency!!)) }
    val source = conversionSource?.let(ConversionSource::valueOf)
    return when (OperationKind.valueOf(kind)) {
        OperationKind.EXPENSE -> OperationDetails.Expense(
            AccountId(outcomeAccountId!!.toUuid()), outcomeAmount!!, category, payee, original, source,
        )
        OperationKind.INCOME -> OperationDetails.Income(
            AccountId(incomeAccountId!!.toUuid()), incomeAmount!!, category, payee, original, source,
        )
        OperationKind.TRANSFER -> OperationDetails.Transfer(
            AccountId(outcomeAccountId!!.toUuid()), outcomeAmount!!,
            AccountId(incomeAccountId!!.toUuid()), incomeAmount!!, category,
        )
        OperationKind.DEBT -> if (outcomeAccountId != null) {
            OperationDetails.Debt(AccountId(outcomeAccountId.toUuid()), outcomeAmount!!, DebtDirection.GIVEN, payee!!, category)
        } else {
            OperationDetails.Debt(AccountId(incomeAccountId!!.toUuid()), incomeAmount!!, DebtDirection.RECEIVED, payee!!)
        }
    }
}
