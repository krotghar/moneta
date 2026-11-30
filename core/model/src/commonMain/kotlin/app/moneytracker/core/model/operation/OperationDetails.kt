package app.moneytracker.core.model.operation

import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.payee.PayeeId

enum class OperationKind { EXPENSE, INCOME, TRANSFER, DEBT }

enum class DebtDirection { GIVEN, RECEIVED }

private fun requirePositive(amountMinor: Long) {
    if (amountMinor <= 0) throw DomainException.InvalidInput("Amount must be positive: $amountMinor")
}

sealed interface OperationDetails {
    val kind: OperationKind

    data class Expense(
        val accountId: AccountId,
        val amountMinor: Long,
        val categoryId: CategoryId?,
        val payeeId: PayeeId?,
    ) : OperationDetails {
        override val kind: OperationKind get() = OperationKind.EXPENSE

        init {
            requirePositive(amountMinor)
        }
    }

    data class Income(
        val accountId: AccountId,
        val amountMinor: Long,
        val categoryId: CategoryId?,
        val payeeId: PayeeId?,
    ) : OperationDetails {
        override val kind: OperationKind get() = OperationKind.INCOME

        init {
            requirePositive(amountMinor)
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
