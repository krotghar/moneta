package app.moneta.feature.accounts.card

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RecurrenceText
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.plan.LoanSchedule
import app.moneta.core.model.account.plan.accruals
import app.moneta.core.model.account.plan.endDate
import app.moneta.core.model.account.plan.loanPrincipalMinor
import app.moneta.core.model.account.plan.loanProgress
import app.moneta.core.model.account.plan.nextIndex
import app.moneta.core.model.account.plan.progress
import app.moneta.core.model.account.plan.schedule
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.lastDate
import app.moneta.feature.accounts.logic.approx
import app.moneta.feature.accounts.logic.goalHint
import app.moneta.feature.accounts.logic.goalTitle
import app.moneta.feature.accounts.logic.loanPlanOf
import app.moneta.feature.accounts.logic.plainAmount
import kotlinx.datetime.LocalDate

/** The goal block of a card: [fraction] is 0..1 of the bar, [percent] the number next to it. */
data class GoalUi(val title: String, val percent: Int, val fraction: Float, val hint: String)

data class AccrualUi(val date: String, val interest: String, val balanceAfter: String)

/** [remaining] is the loan left to pay; [caption] is `выплачено 1 150 000 из 3 000 000 ֏ тела`. */
data class LoanProgressUi(val remaining: Money, val percent: Int, val fraction: Float, val caption: String)

/** [amount] arrives on the loan account; [period] is `каждый месяц, 28-го`. */
data class LoanRuleUi(val id: RecurringOperationId, val text: String, val amount: Money, val period: String)

enum class LoanRowState { Paid, Next, Future }

/** The next loan payment on the card: [payment] carries the currency. */
data class LoanNextUi(val date: String, val payment: String)

/** The extra blocks of the account card: a goal for any account, interest for a deposit, the schedule for a loan. */
sealed interface CardPlan {
    data class GoalOnly(val goal: GoalUi) : CardPlan

    data class Deposit(
        val goal: GoalUi?,
        val accruals: List<AccrualUi>,
        val expanded: Boolean,
    ) : CardPlan

    /** [schedule] — the schedule is built, so the link to the full one is shown; otherwise [note] says why not. */
    data class Loan(
        val progress: LoanProgressUi?,
        val rule: LoanRuleUi?,
        val next: LoanNextUi?,
        val schedule: Boolean,
        val note: String?,
    ) : CardPlan
}

internal object CardPlanMapper {
    const val NO_TERM_NOTE = "График не построить: не задан срок в месяцах"
    const val BELOW_INTEREST_NOTE = "Платёж меньше процентов — проверьте условия"
    const val NO_PLAN_NOTE = "График не построить: не задана сумма кредита"
    private const val COLLAPSED_ROWS = 4

    fun map(account: Account, balanceMinor: Long, today: LocalDate, depositExpanded: Boolean, rule: LoanRuleUi?): CardPlan? {
        val goal = goalUi(account, balanceMinor, today)
        return when (account.type) {
            AccountType.DEPOSIT -> deposit(account, balanceMinor, today, depositExpanded, goal)
            AccountType.LOAN -> loan(account, balanceMinor, today, rule)
            else -> goal?.let { CardPlan.GoalOnly(it) }
        }
    }

    private fun goalUi(account: Account, balanceMinor: Long, today: LocalDate): GoalUi? {
        val goal = account.goal ?: return null
        val progress = progress(balanceMinor, goal)
        return GoalUi(
            title = goalTitle(goal, account.currency, today),
            percent = progress.percent,
            fraction = progress.percent / 100f,
            hint = goalHint(balanceMinor, goal, account.currency, account.loanTerms, today),
        )
    }

    private fun deposit(account: Account, balanceMinor: Long, today: LocalDate, expanded: Boolean, goal: GoalUi?): CardPlan.Deposit {
        val terms = account.loanTerms
        val end = terms?.endDate()
        val all = if (terms == null) emptyList() else accruals(balanceMinor, terms, today, null)
        val whole = expanded && end != null
        val shown = if (whole) all else all.take(COLLAPSED_ROWS)
        val showYear = whole
        return CardPlan.Deposit(
            goal = goal,
            accruals = shown.map {
                AccrualUi(
                    date = if (showYear && it.date.year != today.year) "${RuDates.dayMonth(it.date)} ${it.date.year}" else RuDates.dayMonth(it.date),
                    interest = "≈ " + formatAmount(approx(it.interestMinor, account.currency), AmountSign.None, wholeUnits = true),
                    balanceAfter = formatAmount(approx(it.balanceAfterMinor, account.currency), AmountSign.Auto, wholeUnits = true),
                )
            },
            expanded = expanded && all.isNotEmpty(),
        )
    }

    private fun loan(account: Account, balanceMinor: Long, today: LocalDate, rule: LoanRuleUi?): CardPlan.Loan {
        val principal = loanPrincipalMinor(account)
        val progress = principal?.let {
            val value = loanProgress(balanceMinor, it)
            LoanProgressUi(
                remaining = Money(value.remainingMinor, account.currency),
                percent = value.percent,
                fraction = value.percent / 100f,
                caption = "выплачено ${plainAmount(value.paidMinor, account.currency)} из " +
                    "${formatAmount(Money(value.principalMinor, account.currency), AmountSign.None, wholeUnits = true)} тела",
            )
        }
        val terms = account.loanTerms
        val plan = loanPlanOf(account)
        if (terms == null) return CardPlan.Loan(progress, rule, next = null, schedule = false, note = CardPlanMapper.NO_TERM_NOTE)
        if (plan == null) return CardPlan.Loan(progress, rule, next = null, schedule = false, note = NO_PLAN_NOTE)
        return when (val built = schedule(terms, plan)) {
            LoanSchedule.NoTerm -> CardPlan.Loan(progress, rule, next = null, schedule = false, note = NO_TERM_NOTE)
            LoanSchedule.PaymentBelowInterest -> CardPlan.Loan(progress, rule, next = null, schedule = false, note = BELOW_INTEREST_NOTE)
            is LoanSchedule.Rows -> {
                val next = built.rows.nextIndex(today)?.let { built.rows[it] }?.let {
                    LoanNextUi(
                        date = RuDates.dayMonthShort(it.date),
                        payment = formatAmount(approx(it.paymentMinor, account.currency), AmountSign.None, wholeUnits = true),
                    )
                }
                CardPlan.Loan(progress, rule, next, schedule = built.rows.isNotEmpty(), note = null)
            }
        }
    }

    /** The first live rule that is a transfer to the loan account, by start date; the source name is [accountNames]. */
    fun loanRule(
        loanId: AccountId,
        loanName: String,
        loanCurrency: CurrencyCode,
        rules: List<RecurringOperation>,
        accountNames: Map<AccountId, String>,
        today: LocalDate,
    ): LoanRuleUi? {
        val rule = rules
            .filter { (it.details as? OperationDetails.Transfer)?.toAccountId == loanId }
            .filter { it.rule.endDate?.let { end -> end >= today } ?: true }
            .filter { it.rule.lastDate()?.let { last -> last >= today } ?: true }
            .minByOrNull { it.rule.startDate } ?: return null
        val details = rule.details as OperationDetails.Transfer
        val source = accountNames[details.fromAccountId]
        val day = if (rule.rule.unit == PeriodUnit.MONTH) ", ${rule.rule.effectiveMonthDay}-го" else ""
        val from = if (source != null) " со счёта «$source»" else ""
        return LoanRuleUi(rule.id, "Регулярная «${rule.comment ?: loanName}»$from$day", Money(details.toAmountMinor, loanCurrency), RecurrenceText.describe(rule.rule))
    }
}
