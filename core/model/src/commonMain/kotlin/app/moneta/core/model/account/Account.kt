package app.moneta.core.model.account

import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.rate.Bank
import kotlinx.datetime.LocalDate
import kotlin.jvm.JvmInline
import kotlin.uuid.Uuid

@JvmInline
value class AccountId(val value: Uuid)

enum class AccountType { CASH, CARD, BANK_ACCOUNT, DEPOSIT, LOAN }

/** The card scheme: Visa adds its 2 % markup when a purchase in a non-USD currency is converted to USD. */
enum class PaymentSystem { VISA, MASTERCARD }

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
    /** The bank whose rate converts a foreign-currency purchase on this account; `null` — the official rate. */
    val rateBank: Bank? = null,
    val paymentSystem: PaymentSystem? = null,
    /** Counted in the savings reserve; read only for accounts outside the budget. */
    val countInSavings: Boolean = true,
    val goal: AccountGoal? = null,
    val loanPlan: LoanPlan? = null,
)

/** Cards and bank accounts have a bank statement to reconcile with. */
fun AccountType.hasBankStatement(): Boolean = this == AccountType.CARD || this == AccountType.BANK_ACCOUNT

fun AccountType.countsInSavingsByDefault(): Boolean = this != AccountType.LOAN

data class AccountBalance(val accountId: AccountId, val balance: Money)
