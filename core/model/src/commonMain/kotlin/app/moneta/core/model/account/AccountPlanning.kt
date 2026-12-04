package app.moneta.core.model.account

import app.moneta.core.model.common.DomainException
import kotlinx.datetime.LocalDate

data class AccountGoal(val amountMinor: Long, val date: LocalDate?) {
    init {
        if (amountMinor <= 0) throw DomainException.InvalidInput("Goal amount must be positive")
    }
}

enum class LoanPaymentKind { ANNUITY, DIFFERENTIATED }

/** Loan data beyond [LoanTerms]: [principalMinor] is the loan amount, [manualPaymentMinor] a payment set by hand. */
data class LoanPlan(val principalMinor: Long, val kind: LoanPaymentKind, val manualPaymentMinor: Long?) {
    init {
        if (principalMinor <= 0) throw DomainException.InvalidInput("Loan amount must be positive")
        if (manualPaymentMinor != null && manualPaymentMinor <= 0) {
            throw DomainException.InvalidInput("Loan payment must be positive")
        }
    }
}
