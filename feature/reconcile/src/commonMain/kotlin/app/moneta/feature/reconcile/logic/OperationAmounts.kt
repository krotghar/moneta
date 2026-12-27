package app.moneta.feature.reconcile.logic

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.OperationDetails

/** [details] with the amount of the side of [accountId] set to [amountMinor]; `null` — the operation is not on it. */
internal fun withAmount(
    details: OperationDetails,
    accountId: AccountId,
    amountMinor: Long,
    currencies: Map<AccountId, CurrencyCode>,
): OperationDetails? = when (details) {
    is OperationDetails.Expense -> details.takeIf { it.accountId == accountId }?.copy(
        amountMinor = amountMinor,
        conversionSource = if (details.original != null) ConversionSource.BANK_CARD else details.conversionSource,
    )
    is OperationDetails.Income -> details.takeIf { it.accountId == accountId }?.copy(
        amountMinor = amountMinor,
        conversionSource = if (details.original != null) ConversionSource.BANK_CARD else details.conversionSource,
    )
    is OperationDetails.Debt -> details.takeIf { it.accountId == accountId }?.copy(amountMinor = amountMinor)
    is OperationDetails.Transfer -> {
        // Within one currency both sides are the same amount; across currencies only this side is known.
        val sameCurrency = currencies[details.fromAccountId] == currencies[details.toAccountId]
        when (accountId) {
            details.fromAccountId -> if (sameCurrency) details.copy(fromAmountMinor = amountMinor, toAmountMinor = amountMinor) else details.copy(fromAmountMinor = amountMinor)
            details.toAccountId -> if (sameCurrency) details.copy(fromAmountMinor = amountMinor, toAmountMinor = amountMinor) else details.copy(toAmountMinor = amountMinor)
            else -> null
        }
    }
}

/** [details] with the side of [accountId] moved to [target]; `null` — the operation is not on it. */
internal fun withAccount(details: OperationDetails, accountId: AccountId, target: AccountId): OperationDetails? = when (details) {
    is OperationDetails.Expense -> details.takeIf { it.accountId == accountId }?.copy(accountId = target)
    is OperationDetails.Income -> details.takeIf { it.accountId == accountId }?.copy(accountId = target)
    is OperationDetails.Debt -> details.takeIf { it.accountId == accountId }?.copy(accountId = target)
    is OperationDetails.Transfer -> when (accountId) {
        details.fromAccountId -> details.copy(fromAccountId = target)
        details.toAccountId -> details.copy(toAccountId = target)
        else -> null
    }
}
