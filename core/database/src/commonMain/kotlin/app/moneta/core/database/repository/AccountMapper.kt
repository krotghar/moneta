package app.moneta.core.database.repository

import app.moneta.core.database.internal.externalRefOf
import app.moneta.core.database.internal.metaOf
import app.moneta.core.database.internal.toBool
import app.moneta.core.database.internal.toDb
import app.moneta.core.database.internal.toDbDate
import app.moneta.core.database.internal.toLocalDate
import app.moneta.core.database.internal.toUuid
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.account.PaymentSystem
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.rate.Bank
import app.moneta.core.database.Account as AccountRow

internal fun AccountRow.toDomain(): Account {
    val currencyCode = CurrencyCode(currency)
    return Account(
        id = AccountId(id.toUuid()),
        name = name,
        type = AccountType.valueOf(type),
        currency = currencyCode,
        inBudget = in_budget.toBool(),
        archived = archived.toBool(),
        startBalance = Money(start_balance, currencyCode),
        startDate = start_date.toLocalDate(),
        loanTerms = terms_interest_rate?.let { rate ->
            LoanTerms(
                interestRatePercent = FixedDecimal(rate),
                startDate = terms_start_date!!.toLocalDate(),
                periodCount = terms_period_count?.toInt(),
                periodUnit = terms_period_unit?.let(PeriodUnit::valueOf),
                capitalization = (terms_capitalization ?: 0L).toBool(),
                payoffStep = terms_payoff_step?.toInt(),
                payoffUnit = terms_payoff_unit?.let(PeriodUnit::valueOf),
            )
        },
        externalRef = externalRefOf(external_source, external_id),
        meta = metaOf(created_at, updated_at, deleted_at, author_id),
        rateBank = rate_bank?.let(Bank::valueOf),
        paymentSystem = payment_system?.let(PaymentSystem::valueOf),
        countInSavings = count_in_savings.toBool(),
        goal = goal_amount?.let { AccountGoal(it, goal_date?.toLocalDate()) },
        loanPlan = loan_amount?.let {
            LoanPlan(it, loan_payment_kind?.let(LoanPaymentKind::valueOf) ?: LoanPaymentKind.ANNUITY, loan_payment)
        },
    )
}

internal fun LoanTerms?.termsStartDate(): Long? = this?.startDate?.toDbDate()

internal fun LoanTerms?.capitalizationDb(): Long? = this?.capitalization?.toDb()
