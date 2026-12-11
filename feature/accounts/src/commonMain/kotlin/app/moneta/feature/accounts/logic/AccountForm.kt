package app.moneta.feature.accounts.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.account.PaymentSystem
import app.moneta.core.model.account.countsInSavingsByDefault
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.plan.LoanSchedule
import app.moneta.core.model.account.plan.effectivePaymentMinor
import app.moneta.core.model.account.plan.endDate
import app.moneta.core.model.account.plan.loanPrincipalMinor
import app.moneta.core.model.account.plan.schedule
import app.moneta.core.model.account.plan.termMonths
import app.moneta.core.model.account.plan.withEndDate
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.rate.Bank
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

/** Currencies offered under the currency field. */
internal val SUGGESTED_CURRENCIES = listOf("AMD", "USD", "EUR", "RUB", "GEL")

enum class AccountFormError(val text: String) {
    EmptyName("Введите название счёта"),
    BadCurrency("Валюта — три латинские буквы, например AMD"),
    BadBalance("Начальный остаток — число, например 1500,50"),
    BadRate("Ставка — число от 0 до 100"),
    BadDepositEnd("Дата окончания — позже даты открытия"),
    BadLoanAmount("Сумма кредита — больше нуля"),
    BadTerm("Срок — от 1 до 600 месяцев"),
    BadPayment("Платёж — больше нуля"),
    PaymentBelowInterest("Платёж меньше процентов — кредит не погасится"),
    BadGoalAmount("Сумма цели — больше нуля"),
}

sealed interface AccountFormResult {
    data class Valid(
        val input: AccountInput,
        val goal: AccountGoal? = null,
        val loanPlan: LoanPlan? = null,
    ) : AccountFormResult
    data class Invalid(val errors: List<AccountFormError>) : AccountFormResult
}

/**
 * The card scheme chips of the form. The model keeps only Visa and Mastercard, so [Other] and [None] are both stored
 * as «not set».
 */
enum class PaymentChoice { None, Visa, Mastercard, Other }

/** How often a deposit pays interest; [AtEnd] — once, at the end of the term. */
enum class PayoffChoice(val step: Int?, val unit: PeriodUnit?) {
    Monthly(1, PeriodUnit.MONTH),
    Quarterly(3, PeriodUnit.MONTH),
    Yearly(1, PeriodUnit.YEAR),
    AtEnd(null, null),
}

private sealed interface LoanDraft {
    data object Empty : LoanDraft
    data class Ready(val terms: LoanTerms, val plan: LoanPlan) : LoanDraft
    data class Bad(val errors: List<AccountFormError>) : LoanDraft
}

/**
 * Text state of the account form. The terms of a deposit and a loan and the goal come from their own fields;
 * [loanTerms] is kept as it is for the other types.
 */
data class AccountForm(
    val name: String,
    val type: AccountType,
    val currency: String,
    val startBalance: String,
    val startDate: LocalDate,
    /** `null` means «by type»: a deposit and a loan stay off budget until the switch is touched. */
    val inBudget: Boolean?,
    val archived: Boolean,
    val loanTerms: LoanTerms?,
    /** The bank whose rate converts purchases in another currency; only a card has it. */
    val rateBank: Bank? = null,
    val paymentChoice: PaymentChoice = PaymentChoice.None,
    /** `null` means «by type»: the account follows the selected type until the switch is touched. */
    val countInSavings: Boolean? = null,
    val rate: String = "",
    val depositOpen: LocalDate = startDate,
    val depositEnd: LocalDate? = null,
    val payoff: PayoffChoice = PayoffChoice.Monthly,
    val capitalize: Boolean = true,
    val loanAmount: String = "",
    val issued: YearMonth = YearMonth(startDate.year, startDate.month),
    val termMonths: String = "",
    val payDay: Int = startDate.day.coerceAtMost(MAX_PAY_DAY),
    val paymentKind: LoanPaymentKind = LoanPaymentKind.ANNUITY,
    val manualPayment: String = "",
    /** `null` means «by type»: on for a deposit until the switch is touched. */
    val goalOn: Boolean? = null,
    val goalAmount: String = "",
    val goalDate: LocalDate? = null,
    /** The stored plan of a loan; kept while the loan fields are not touched. */
    val loanPlan: LoanPlan? = null,
    /** The form as it was opened from an account: the terms and the plan are rebuilt only when their fields differ from it. */
    val baseline: AccountForm? = null,
) {
    private fun planKey(): List<Any?> = listOf(
        type, currency, rate, depositOpen, depositEnd, payoff, capitalize, loanAmount, issued, termMonths, payDay, paymentKind, manualPayment,
    )

    private fun planUntouched(): Boolean =
        (type == AccountType.DEPOSIT || type == AccountType.LOAN) && baseline != null && planKey() == baseline.planKey()

    fun savingsOn(): Boolean = countInSavings ?: type.countsInSavingsByDefault()

    fun budgetOn(): Boolean = inBudget ?: type.inBudgetByDefault()

    fun goalActive(): Boolean = type != AccountType.LOAN && (goalOn ?: (type == AccountType.DEPOSIT))

    /** «По этим данным построим график: платёж N ֏…»; `null` while the loan data is not enough. */
    fun paymentHint(today: LocalDate): String? {
        if (type != AccountType.LOAN) return null
        val currencyCode = currencyOrNull() ?: return null
        val draft = loanDraft(currencyCode) as? LoanDraft.Ready ?: return null
        val payment = effectivePaymentMinor(draft.terms, draft.plan, today) ?: return null
        val amount = formatAmount(approx(payment, currencyCode), AmountSign.None, wholeUnits = true)
        return "По этим данным построим график: платёж $amount. Не совпадает с банком — поправьте платёж вручную."
    }

    private fun currencyOrNull(): CurrencyCode? = currency.trim().uppercase().takeIf { CURRENCY_PATTERN.matches(it) }?.let(::CurrencyCode)

    private fun parseRate(): FixedDecimal? {
        val text = rate.filterNot { it.isWhitespace() || it == '\u2060' }.replace(',', '.')
        if (text.isEmpty()) return null
        val value = try {
            FixedDecimal.parse(text)
        } catch (e: IllegalArgumentException) {
            return null
        } catch (e: ArithmeticException) {
            return null
        }
        return value.takeIf { it.scaled >= 0 && it <= MAX_RATE }
    }

    private fun parseMinor(text: String, currency: CurrencyCode): Long? {
        val clean = text.filterNot { it.isWhitespace() || it == '\u2060' }.replace(',', '.')
        if (clean.isEmpty()) return null
        return try {
            Money.ofDecimal(clean, currency).amountMinor
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: ArithmeticException) {
            null
        }
    }

    /** The issue month and the payment day are as in [date], whose day 29–31 the form can only show as 28. */
    private fun sameStartDay(date: LocalDate): Boolean =
        issued == YearMonth(date.year, date.month) && payDay == date.day.coerceAtMost(MAX_PAY_DAY)

    private fun loanDraft(currency: CurrencyCode): LoanDraft {
        if (loanAmount.isBlank() && rate.isBlank() && termMonths.isBlank()) return LoanDraft.Empty
        val errors = mutableListOf<AccountFormError>()
        val principal = parseMinor(loanAmount, currency)?.takeIf { it > 0 }
        if (principal == null) errors += AccountFormError.BadLoanAmount
        val percent = parseRate()
        if (percent == null) errors += AccountFormError.BadRate
        val original = loanTerms.takeIf { baseline?.type == AccountType.LOAN }
        val keepTerm = termMonths.isBlank() && original?.periodCount != null && original.periodUnit != null && original.termMonths() == null
        val months = termMonths.trim().toIntOrNull()?.takeIf { it in 1..MAX_TERM_MONTHS }
        if (months == null && !keepTerm) errors += AccountFormError.BadTerm
        val manual = if (manualPayment.isBlank()) null else parseMinor(manualPayment, currency)?.takeIf { it > 0 }
        if (manualPayment.isNotBlank() && manual == null) errors += AccountFormError.BadPayment
        if (errors.isNotEmpty() || principal == null || percent == null || (months == null && !keepTerm)) return LoanDraft.Bad(errors)
        val terms = LoanTerms(
            interestRatePercent = percent,
            startDate = if (original != null && sameStartDay(original.startDate)) {
                original.startDate
            } else {
                LocalDate(issued.year, issued.month, payDay.coerceIn(1, MAX_PAY_DAY))
            },
            periodCount = if (keepTerm) original.periodCount else months,
            periodUnit = if (keepTerm) original.periodUnit else PeriodUnit.MONTH,
            capitalization = original?.capitalization ?: false,
            payoffStep = original?.payoffStep,
            payoffUnit = original?.payoffUnit,
        )
        return LoanDraft.Ready(terms, LoanPlan(principal, paymentKind, manual))
    }

    private fun depositTerms(errors: MutableList<AccountFormError>): LoanTerms? {
        if (rate.isBlank()) return null
        val percent = parseRate()
        if (percent == null) {
            errors += AccountFormError.BadRate
            return null
        }
        val end = depositEnd
        if (end != null && end <= depositOpen) {
            errors += AccountFormError.BadDepositEnd
            return null
        }
        val terms = LoanTerms(percent, depositOpen, null, null, capitalize, payoff.step, payoff.unit)
        return if (end == null) terms else terms.withEndDate(end)
    }

    /** Bank and payment system to store: only a card has them, any other type converts by the official rate. */
    fun rateSettings(): Pair<Bank?, PaymentSystem?> {
        if (type != AccountType.CARD) return null to null
        val system = when (paymentChoice) {
            PaymentChoice.Visa -> PaymentSystem.VISA
            PaymentChoice.Mastercard -> PaymentSystem.MASTERCARD
            PaymentChoice.Other, PaymentChoice.None -> null
        }
        return rateBank to system
    }

    fun validate(): AccountFormResult {
        val errors = mutableListOf<AccountFormError>()
        if (name.trim().isEmpty()) errors += AccountFormError.EmptyName
        val code = currency.trim().uppercase()
        val currencyCode = if (CURRENCY_PATTERN.matches(code)) CurrencyCode(code) else null
        if (currencyCode == null) errors += AccountFormError.BadCurrency
        val balanceText = startBalance.filterNot { it.isWhitespace() || it == '\u2060' }.replace(',', '.')
        val balanceMinor = if (currencyCode == null) {
            null
        } else if (balanceText.isEmpty()) {
            0L
        } else {
            try {
                Money.ofDecimal(balanceText, currencyCode).amountMinor
            } catch (e: NumberFormatException) {
                null
            } catch (e: ArithmeticException) {
                null
            }
        }
        if (currencyCode != null && balanceMinor == null) errors += AccountFormError.BadBalance

        var terms: LoanTerms? = loanTerms
        var plan: LoanPlan? = null
        when (type) {
            AccountType.DEPOSIT -> terms = if (planUntouched()) loanTerms else depositTerms(errors)
            AccountType.LOAN -> if (planUntouched()) {
                plan = loanPlan
            } else if (currencyCode != null) {
                when (val draft = loanDraft(currencyCode)) {
                    LoanDraft.Empty -> terms = null
                    is LoanDraft.Bad -> errors += draft.errors
                    is LoanDraft.Ready -> {
                        terms = draft.terms
                        plan = draft.plan
                        if (draft.plan.manualPaymentMinor != null && schedule(draft.terms, draft.plan) == LoanSchedule.PaymentBelowInterest) {
                            errors += AccountFormError.PaymentBelowInterest
                        }
                    }
                }
            }
            else -> Unit
        }
        var goal: AccountGoal? = null
        if (goalActive() && currencyCode != null) {
            val amount = parseMinor(goalAmount, currencyCode)?.takeIf { it > 0 }
            if (amount == null) {
                if (goalOn != null || goalAmount.isNotBlank()) errors += AccountFormError.BadGoalAmount
            } else {
                goal = AccountGoal(amount, goalDate)
            }
        }

        if (errors.isNotEmpty() || currencyCode == null || balanceMinor == null) return AccountFormResult.Invalid(errors)
        val newLoan = type == AccountType.LOAN && plan != null && balanceText.isEmpty() && terms != null
        return AccountFormResult.Valid(
            input = AccountInput(
                name = name.trim(),
                type = type,
                currency = currencyCode,
                inBudget = budgetOn(),
                archived = archived,
                startBalanceMinor = if (newLoan) -plan.principalMinor else balanceMinor,
                startDate = if (newLoan) terms.startDate else startDate,
                loanTerms = terms,
            ),
            goal = goal,
            loanPlan = plan,
        )
    }

    companion object {
        private val CURRENCY_PATTERN = Regex("[A-Z]{3}")
        private val MAX_RATE = FixedDecimal.parse("100")
        const val MAX_PAY_DAY = 28
        const val MAX_TERM_MONTHS = 600

        fun blank(currency: CurrencyCode, today: LocalDate): AccountForm = AccountForm(
            name = "",
            type = AccountType.CARD,
            currency = currency.value,
            startBalance = "",
            startDate = today,
            inBudget = null,
            archived = false,
            loanTerms = null,
        )

        private fun decimalText(minor: Long, currency: CurrencyCode): String =
            Money(minor, currency).toDecimalString().replace('.', ',').removeSuffix(",00")

        fun of(account: Account): AccountForm {
            val terms = account.loanTerms
            val goal = account.goal
            val plan = account.loanPlan
            val principal = plan?.principalMinor ?: if (account.type == AccountType.LOAN) loanPrincipalMinor(account) else null
            val form = baseOf(account).copy(
                rate = terms?.interestRatePercent?.toPlainString()?.replace('.', ',').orEmpty(),
                depositOpen = terms?.startDate ?: account.startDate,
                depositEnd = terms?.endDate(),
                payoff = PayoffChoice.entries.firstOrNull { it.step == terms?.payoffStep && it.unit == terms?.payoffUnit }
                    ?: PayoffChoice.Monthly,
                capitalize = terms?.capitalization ?: true,
                loanAmount = principal?.let { decimalText(it, account.currency) }.orEmpty(),
                issued = (terms?.startDate ?: account.startDate).let { YearMonth(it.year, it.month) },
                termMonths = terms?.termMonths()?.toString().orEmpty(),
                payDay = (terms?.startDate ?: account.startDate).day.coerceAtMost(MAX_PAY_DAY),
                paymentKind = plan?.kind ?: LoanPaymentKind.ANNUITY,
                manualPayment = plan?.manualPaymentMinor?.let { decimalText(it, account.currency) }.orEmpty(),
                goalOn = goal != null,
                goalAmount = goal?.let { decimalText(it.amountMinor, account.currency) }.orEmpty(),
                goalDate = goal?.date,
                loanPlan = plan,
            )
            return form.copy(baseline = form)
        }

        private fun baseOf(account: Account): AccountForm = AccountForm(
            name = account.name,
            type = account.type,
            currency = account.currency.value,
            startBalance = account.startBalance.toDecimalString().replace('.', ','),
            startDate = account.startDate,
            inBudget = account.inBudget,
            archived = account.archived,
            loanTerms = account.loanTerms,
            countInSavings = account.countInSavings,
            rateBank = account.rateBank,
            paymentChoice = when (account.paymentSystem) {
                PaymentSystem.VISA -> PaymentChoice.Visa
                PaymentSystem.MASTERCARD -> PaymentChoice.Mastercard
                null -> PaymentChoice.None
            },
        )
    }
}

/** Money people spend from goes into the budget; a deposit and a loan are only tracked. */
internal fun AccountType.inBudgetByDefault(): Boolean = this != AccountType.DEPOSIT && this != AccountType.LOAN

internal fun Account.toInput(inBudget: Boolean = this.inBudget, archived: Boolean = this.archived): AccountInput =
    AccountInput(
        name = name,
        type = type,
        currency = currency,
        inBudget = inBudget,
        archived = archived,
        startBalanceMinor = startBalance.amountMinor,
        startDate = startDate,
        loanTerms = loanTerms,
    )
