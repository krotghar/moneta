package app.moneytracker.core.model.account

import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlin.jvm.JvmInline
import kotlin.uuid.Uuid

@JvmInline
value class AccountId(val value: Uuid)

enum class AccountType { CASH, CARD, BANK_ACCOUNT, DEPOSIT, LOAN }

data class LoanTerms(
    val interestRatePercent: FixedDecimal,
    val startDate: LocalDate,
    val periodCount: Int?,
    val periodUnit: PeriodUnit?,
    val capitalization: Boolean,
    val payoffStep: Int?,
    val payoffUnit: PeriodUnit?,
)

data class AccountInput(
    val name: String,
    val type: AccountType,
    val currency: CurrencyCode,
    val inBudget: Boolean,
    val archived: Boolean,
    val startBalanceMinor: Long,
    val startDate: LocalDate,
    val loanTerms: LoanTerms?,
) {
    init {
        if (name.trim().isEmpty()) throw DomainException.InvalidInput("Account name must not be blank")
    }
}

data class Account(
    val id: AccountId,
    val name: String,
    val type: AccountType,
    val currency: CurrencyCode,
    val inBudget: Boolean,
    val archived: Boolean,
    val startBalance: Money,
    val startDate: LocalDate,
    val loanTerms: LoanTerms?,
    val externalRef: ExternalRef?,
    val meta: RecordMeta,
)

data class AccountBalance(val accountId: AccountId, val balance: Money)
