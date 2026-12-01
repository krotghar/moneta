package app.moneytracker.core.model.operation

import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.payee.PayeeId

enum class OperationKind { EXPENSE, INCOME, TRANSFER, DEBT }

enum class DebtDirection { GIVEN, RECEIVED }

private fun requirePositive(amountMinor: Long) {
    if (amountMinor <= 0) throw DomainException.InvalidInput("Amount must be positive: $amountMinor")
}

private fun requireOriginal(original: Money?, source: ConversionSource?) {
    if ((original == null) != (source == null)) {
        throw DomainException.InvalidInput("Original amount and its conversion source go together")
    }
    original?.let { requirePositive(it.amountMinor) }
}

sealed interface OperationDetails {
    val kind: OperationKind

    /**
     * [amountMinor] is in the account currency and is what balances and the budget count. [original] is the amount in
     * the currency of the purchase when it differs from the account currency; [conversionSource] says where
     * [amountMinor] came from then.
     */
    data class Expense(
        val accountId: AccountId,
        val amountMinor: Long,
        val categoryId: CategoryId?,
        val payeeId: PayeeId?,
        val original: Money? = null,
        val conversionSource: ConversionSource? = null,
    ) : OperationDetails {
        override val kind: OperationKind get() = OperationKind.EXPENSE

        init {
            requirePositive(amountMinor)
            requireOriginal(original, conversionSource)
        }
    }

    /**
     * [amountMinor] is in the account currency and is what balances and the budget count. [original] is the amount in
     * the currency of the purchase when it differs from the account currency; [conversionSource] says where
     * [amountMinor] came from then.
     */
    data class Income(
        val accountId: AccountId,
        val amountMinor: Long,
        val categoryId: CategoryId?,
        val payeeId: PayeeId?,
        val original: Money? = null,
        val conversionSource: ConversionSource? = null,
    ) : OperationDetails {
        override val kind: OperationKind get() = OperationKind.INCOME

        init {
            requirePositive(amountMinor)
            requireOriginal(original, conversionSource)
        }
    }

    data class Transfer(
        val fromAccountId: AccountId,
        val fromAmountMinor: Long,
        val toAccountId: AccountId,
        val toAmountMinor: Long,
        val categoryId: CategoryId?,
    ) : OperationDetails {
        override val kind: OperationKind get() = OperationKind.TRANSFER

        init {
            requirePositive(fromAmountMinor)
            requirePositive(toAmountMinor)
            if (fromAccountId == toAccountId) {
                throw DomainException.InvalidInput("Transfer accounts must differ")
            }
        }
    }

    data class Debt(
        val accountId: AccountId,
        val amountMinor: Long,
        val direction: DebtDirection,
        val counterpartyId: PayeeId,
    ) : OperationDetails {
        override val kind: OperationKind get() = OperationKind.DEBT

        init {
            requirePositive(amountMinor)
        }
    }
}
