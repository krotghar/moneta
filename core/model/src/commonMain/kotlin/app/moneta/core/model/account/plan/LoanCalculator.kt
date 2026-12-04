package app.moneta.core.model.account.plan

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.toLongExact
import com.ionspin.kotlin.bignum.integer.BigInteger
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.math.abs

data class LoanRow(
    val number: Int,
    val date: LocalDate,
    val paymentMinor: Long,
    val interestMinor: Long,
    val principalMinor: Long,
    val remainingMinor: Long,
)

sealed interface LoanSchedule {
    data class Rows(val rows: List<LoanRow>) : LoanSchedule
    data object NoTerm : LoanSchedule
    data object PaymentBelowInterest : LoanSchedule
}

data class LoanProgress(val remainingMinor: Long, val paidMinor: Long, val principalMinor: Long, val percent: Int)

fun annuityPaymentMinor(principalMinor: Long, ratePercent: FixedDecimal, months: Int): Long {
    if (months < 1) throw DomainException.InvalidInput("Loan term must be at least one month")
    val p = BigInteger.fromLong(principalMinor)
    val n = monthlyRateNumerator(ratePercent)
    if (n.isZero()) return p.divRound(BigInteger.fromInt(months)).toLongExact()
    val d = monthlyRateDenominator()
    val grown = (d + n).pow(months)
    val numerator = p * n * grown
    val denominator = d * (grown - d.pow(months))
    return numerator.divRound(denominator).toLongExact()
}

fun paymentDate(terms: LoanTerms, k: Int): LocalDate = terms.startDate.plus(k, DateTimeUnit.MONTH)

fun schedule(terms: LoanTerms, plan: LoanPlan): LoanSchedule {
    val months = terms.termMonths()?.takeIf { it >= 1 } ?: return LoanSchedule.NoTerm
    val n = monthlyRateNumerator(terms.interestRatePercent)
    val d = monthlyRateDenominator()
    val manual = plan.manualPaymentMinor
    val fixedPayment = when {
        manual != null -> manual
        plan.kind == LoanPaymentKind.ANNUITY -> annuityPaymentMinor(plan.principalMinor, terms.interestRatePercent, months)
        else -> null
    }
    val differentiatedPrincipal = BigInteger.fromLong(plan.principalMinor)
        .divRound(BigInteger.fromInt(months)).toLongExact()

    val rows = ArrayList<LoanRow>()
    var remaining = plan.principalMinor
    for (k in 1..months) {
        val interest = (BigInteger.fromLong(remaining) * n).divRound(d).toLongExact()
        val candidate = if (fixedPayment != null) fixedPayment - interest else differentiatedPrincipal
        if (k == 1 && manual != null && candidate <= 0) return LoanSchedule.PaymentBelowInterest
        val last = k == months || remaining <= candidate
        val principal = if (last) remaining else candidate
        remaining -= principal
        rows += LoanRow(k, paymentDate(terms, k), principal + interest, interest, principal, remaining)
        if (last) break
    }
    return LoanSchedule.Rows(rows)
}

fun List<LoanRow>.nextIndex(today: LocalDate): Int? = indexOfFirst { it.date >= today }.takeIf { it >= 0 }

fun effectivePaymentMinor(terms: LoanTerms, plan: LoanPlan, today: LocalDate): Long? {
    plan.manualPaymentMinor?.let { return it }
    return when (plan.kind) {
        LoanPaymentKind.ANNUITY -> terms.termMonths()?.takeIf { it >= 1 }
            ?.let { annuityPaymentMinor(plan.principalMinor, terms.interestRatePercent, it) }
        LoanPaymentKind.DIFFERENTIATED -> {
            val rows = (schedule(terms, plan) as? LoanSchedule.Rows)?.rows.orEmpty()
            rows.getOrNull(rows.nextIndex(today) ?: 0)?.paymentMinor
        }
    }
}

fun loanPrincipalMinor(account: Account): Long? =
    account.loanPlan?.principalMinor ?: abs(account.startBalance.amountMinor).takeIf { it > 0 }

fun loanProgress(balanceMinor: Long, principalMinor: Long): LoanProgress {
    val remaining = maxOf(-balanceMinor, 0L)
    val paid = (principalMinor - remaining).coerceIn(0L, principalMinor)
    val percent = (BigInteger.fromLong(paid) * BigInteger.fromInt(100))
        .divRound(BigInteger.fromLong(principalMinor)).intValue()
        .let { if (remaining > 0 && it == 100) 99 else it }
    return LoanProgress(remaining, paid, principalMinor, percent)
}
