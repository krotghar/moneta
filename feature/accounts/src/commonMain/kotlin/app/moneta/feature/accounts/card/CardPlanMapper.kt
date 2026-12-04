package app.moneta.feature.accounts.card

import app.moneta.core.designsystem.format.AmountSign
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
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.lastDate
import app.moneta.feature.accounts.logic.approx
import app.moneta.feature.accounts.logic.approxPlain
import app.moneta.feature.accounts.logic.goalHint
import app.moneta.feature.accounts.logic.goalTitle
import app.moneta.feature.accounts.logic.loanPlanOf
import app.moneta.feature.accounts.logic.plainAmount
import app.moneta.feature.accounts.logic.untilMonthText
import kotlinx.datetime.LocalDate

/** The goal block of a card: [fraction] is 0..1 of the bar, [percent] the number next to it. */
data class GoalUi(val title: String, val percent: Int, val fraction: Float, val hint: String)

data class AccrualUi(val date: String, val interest: String, val balanceAfter: String)

/** [remaining] is the loan left to pay; [caption] is `выплачено 1 150 000 из 3 000 000 ֏ тела`. */
data class LoanProgressUi(val remaining: Money, val percent: Int, val fraction: Float, val caption: String)

data class LoanRuleUi(val id: RecurringOperationId, val text: String)

enum class LoanRowState { Paid, Next, Future }

data class LoanRowUi(val date: String, val payment: String, val remaining: String, val state: LoanRowState)

/** The extra blocks of the account card: a goal for any account, interest for a deposit, the schedule for a loan. */
sealed interface CardPlan {
    data class GoalOnly(val goal: GoalUi) : CardPlan

    data class Deposit(
        val goal: GoalUi?,
        val accruals: List<AccrualUi>,
        val canExpand: Boolean,
        val expanded: Boolean,
        val endLabel: String?,
    ) : CardPlan

    /** [schedule] — the schedule is built, so the link to the full one is shown; otherwise [note] says why not. */
    data class Loan(
        val progress: LoanProgressUi?,
        val rule: LoanRuleUi?,
        val rows: List<LoanRowUi>,
        val schedule: Boolean,
        val note: String?,
        val hasNext: Boolean = false,
    ) : CardPlan
}

internal object CardPlanMapper {
    const val NO_TERM_NOTE = "График не построить: не задан срок в месяцах"
    const val BELOW_INTEREST_NOTE = "Платёж меньше процентов — проверьте условия"
    const val NO_PLAN_NOTE = "График не построить: не задана сумма кредита"
    private const val COLLAPSED_ROWS = 4
    private const val LOAN_WINDOW_BEFORE = 2
    private const val LOAN_WINDOW_SIZE = 6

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
        val canExpand = end != null && all.size > COLLAPSED_ROWS
        val shown = if (expanded && canExpand) all else all.take(COLLAPSED_ROWS)
        val showYear = expanded && canExpand
        return CardPlan.Deposit(
            goal = goal,
            accruals = shown.map {
                AccrualUi(
                    date = if (showYear && it.date.year != today.year) "${RuDates.dayMonth(it.date)} ${it.date.year}" else RuDates.dayMonth(it.date),
                    interest = "≈ " + formatAmount(approx(it.interestMinor, account.currency), AmountSign.None, wholeUnits = true),
                    balanceAfter = formatAmount(approx(it.balanceAfterMinor, account.currency), AmountSign.Auto, wholeUnits = true),
                )
            },
            canExpand = canExpand,
            expanded = expanded && canExpand,
            endLabel = end?.let(::untilMonthText),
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
        if (terms == null) return CardPlan.Loan(progress, rule, emptyList(), schedule = false, note = CardPlanMapper.NO_TERM_NOTE)
        if (plan == null) return CardPlan.Loan(progress, rule, emptyList(), schedule = false, note = NO_PLAN_NOTE)
        return when (val built = schedule(terms, plan)) {
            LoanSchedule.NoTerm -> CardPlan.Loan(progress, rule, emptyList(), schedule = false, note = NO_TERM_NOTE)
            LoanSchedule.PaymentBelowInterest -> CardPlan.Loan(progress, rule, emptyList(), schedule = false, note = BELOW_INTEREST_NOTE)
            is LoanSchedule.Rows -> {
                val next = built.rows.nextIndex(today)
                val from = if (next == null) {
                    maxOf(0, built.rows.size - LOAN_WINDOW_SIZE)
                } else {
                    maxOf(0, minOf(next - LOAN_WINDOW_BEFORE, built.rows.size - LOAN_WINDOW_SIZE))
                }
                val rows = built.rows.withIndex().drop(from).take(LOAN_WINDOW_SIZE).map { (index, row) ->
                    LoanRowUi(
                        date = RuDates.dayMonthShort(row.date),
                        payment = approxPlain(row.paymentMinor, account.currency),
                        remaining = approxPlain(row.remainingMinor, account.currency),
                        state = when {
                            next == null || index < next -> LoanRowState.Paid
                            index == next -> LoanRowState.Next
                            else -> LoanRowState.Future
                        },
                    )
                }
                CardPlan.Loan(progress, rule, rows, schedule = built.rows.isNotEmpty(), note = null, hasNext = next != null)
            }
        }
    }

    /** The first live rule that is a transfer to the loan account, by start date; the source name is [accountNames]. */
    fun loanRule(
        loanId: AccountId,
        loanName: String,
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
        return LoanRuleUi(rule.id, "Регулярная «${rule.comment ?: loanName}»$from$day")
    }
}
