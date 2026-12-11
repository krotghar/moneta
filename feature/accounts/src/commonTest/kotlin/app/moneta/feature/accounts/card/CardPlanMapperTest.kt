package app.moneta.feature.accounts.card

import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.accounts.AMD
import app.moneta.feature.accounts.cardUsd
import app.moneta.feature.accounts.cashAmd
import app.moneta.feature.accounts.depositAmdOffBudget
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlin.uuid.Uuid

private const val SEP = " ⁠"
private const val NB = " "

private val planToday = LocalDate(2026, 12, 1)
private val laterToday = LocalDate(2027, 2, 25)

private val depositTerms = LoanTerms(FixedDecimal.parse("9"), LocalDate(2025, 6, 15), 24, PeriodUnit.MONTH, true, 1, PeriodUnit.MONTH)
private val goalJune = AccountGoal(300_000_000, LocalDate(2027, 6, 15))
private val deposit = depositAmdOffBudget.copy(loanTerms = depositTerms, goal = goalJune)

private val loanTerms = LoanTerms(FixedDecimal.parse("14"), LocalDate(2026, 11, 20), 60, PeriodUnit.MONTH, false, null, null)
private val loan = cashAmd.copy(
    type = AccountType.LOAN,
    name = "Автокредит",
    inBudget = false,
    loanTerms = loanTerms,
    loanPlan = LoanPlan(185_000_000, LoanPaymentKind.ANNUITY, 6_430_000),
)

private val ruleMeta = RecordMeta(
    createdAt = Instant.fromEpochSeconds(0),
    updatedAt = Instant.fromEpochSeconds(0),
    deletedAt = null,
    authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000a1")),
)
private val ruleId = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-0000000000d1"))
private val transferToLoan = RecurringOperation(
    id = ruleId,
    details = OperationDetails.Transfer(cardUsd.id, 6_430_000, loan.id, 6_430_000, null),
    comment = "Автокредит",
    rule = RecurrenceRule(LocalDate(2026, 12, 20), null, PeriodUnit.MONTH, 1, monthDay = 20),
    externalRef = null,
    meta = ruleMeta,
)
private val transferFromLoan = transferToLoan.copy(details = OperationDetails.Transfer(loan.id, 6_430_000, cardUsd.id, 6_430_000, null))
private val names = mapOf(cardUsd.id to "Карта Ameria", loan.id to "Автокредит")

private fun accrual(date: String, interest: String, after: String) =
    AccrualUi(date, "≈ $interest$NB֏", "$after$NB֏")

class CardPlanMapperTest {

    @Test
    fun `WHEN deposit has interest EXPECT four nearest accruals rounded to ten drams`() {
        // Prepare
        val expected = listOf(
            accrual("15 декабря", "15${SEP}000", "2${SEP}015${SEP}000"),
            accrual("15 января", "15${SEP}110", "2${SEP}030${SEP}110"),
            accrual("15 февраля", "15${SEP}230", "2${SEP}045${SEP}340"),
            accrual("15 марта", "15${SEP}340", "2${SEP}060${SEP}680"),
        )

        // Do
        val actual = (CardPlanMapper.map(deposit, 200_000_000, planToday, depositExpanded = false, rule = null) as CardPlan.Deposit).accruals

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit has more than four accruals EXPECT link to the whole schedule until the end`() {
        // Prepare
        val expected = Triple(true, false, "до июня 2027")

        // Do
        val plan = CardPlanMapper.map(deposit, 200_000_000, planToday, depositExpanded = false, rule = null) as CardPlan.Deposit
        val actual = Triple(plan.canExpand, plan.expanded, plan.endLabel)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit schedule is expanded EXPECT every accruals until the end with the year`() {
        // Prepare
        val expected = listOf("15 декабря", "15 января 2027", "15 февраля 2027", "15 марта 2027", "15 апреля 2027", "15 мая 2027", "15 июня 2027")

        // Do
        val plan = CardPlanMapper.map(deposit, 200_000_000, planToday, depositExpanded = true, rule = null) as CardPlan.Deposit
        val actual = plan.accruals.map { it.date }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit has no end EXPECT no way to expand`() {
        // Prepare
        val account = deposit.copy(loanTerms = depositTerms.copy(periodCount = null, periodUnit = null))

        // Do
        val actual = (CardPlanMapper.map(account, 200_000_000, planToday, depositExpanded = true, rule = null) as CardPlan.Deposit).canExpand

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN deposit has a goal EXPECT goal block with progress and hint`() {
        // Prepare
        val expected = GoalUi(
            title = "Цель: 3${SEP}000${SEP}000$NB֏ к июню",
            percent = 67,
            fraction = 0.67f,
            hint = "Осталось 1${SEP}000${SEP}000$NB֏. Чтобы успеть к 15 июня — около 149${SEP}000$NB֏ в месяц " +
                "(с учётом процентов). Это подсказка: сама ничего не переводит.",
        )

        // Do
        val actual = (CardPlanMapper.map(deposit, 200_000_000, planToday, depositExpanded = false, rule = null) as CardPlan.Deposit).goal

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN card has a goal without date EXPECT only the goal block with rest`() {
        // Prepare
        val account = cashAmd.copy(goal = AccountGoal(10_000_000, null))
        val expected = CardPlan.GoalOnly(
            GoalUi("Цель: 100${SEP}000$NB֏", 50, 0.5f, "Осталось 50${SEP}000$NB֏."),
        )

        // Do
        val actual = CardPlanMapper.map(account, 5_000_000, planToday, depositExpanded = false, rule = null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN card has no goal EXPECT no plan`() {
        // Prepare
        val account = cashAmd

        // Do
        val actual = CardPlanMapper.map(account, 5_000_000, planToday, depositExpanded = false, rule = null)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN loan is partly paid EXPECT progress of the principal`() {
        // Prepare
        val account = loan.copy(loanPlan = LoanPlan(300_000_000, LoanPaymentKind.ANNUITY, 6_430_000))
        val expected = LoanProgressUi(Money(185_000_000, AMD), 38, 0.38f, "выплачено 1${SEP}150${SEP}000 из 3${SEP}000${SEP}000$NB֏ тела")

        // Do
        val actual = (CardPlanMapper.map(account, -185_000_000, planToday, depositExpanded = false, rule = null) as CardPlan.Loan).progress

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan payment is next EXPECT window of six rows with paid next and later ones`() {
        // Prepare
        val row = { date: String, remaining: String, state: LoanRowState ->
            LoanRowUi(date, "64${SEP}300", remaining, state)
        }
        val expected = listOf(
            row("20 янв", "1${SEP}764${SEP}070", LoanRowState.Paid),
            row("20 фев", "1${SEP}720${SEP}350", LoanRowState.Paid),
            row("20 мар", "1${SEP}676${SEP}120", LoanRowState.Next),
            row("20 апр", "1${SEP}631${SEP}370", LoanRowState.Future),
            row("20 мая", "1${SEP}586${SEP}110", LoanRowState.Future),
            row("20 июн", "1${SEP}540${SEP}310", LoanRowState.Future),
        )

        // Do
        val actual = (CardPlanMapper.map(loan, -185_000_000, laterToday, depositExpanded = false, rule = null) as CardPlan.Loan).rows

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan payment date is today EXPECT that row next`() {
        // Prepare
        val expected = LoanRowState.Next

        // Do
        val rows = (CardPlanMapper.map(loan, -185_000_000, LocalDate(2026, 12, 20), depositExpanded = false, rule = null) as CardPlan.Loan).rows
        val actual = rows.first { it.date == "20 дек" }.state

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan has no term in months EXPECT note instead of rows`() {
        // Prepare
        val account = loan.copy(loanTerms = loanTerms.copy(periodUnit = PeriodUnit.DAY))
        val expected = Triple(emptyList<LoanRowUi>(), false, CardPlanMapper.NO_TERM_NOTE)

        // Do
        val plan = CardPlanMapper.map(account, -185_000_000, planToday, depositExpanded = false, rule = null) as CardPlan.Loan
        val actual = Triple(plan.rows, plan.schedule, plan.note)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual payment is below interest EXPECT note about the payment`() {
        // Prepare
        val account = loan.copy(loanPlan = LoanPlan(185_000_000, LoanPaymentKind.ANNUITY, 1_000_000))
        val expected = CardPlanMapper.BELOW_INTEREST_NOTE

        // Do
        val actual = (CardPlanMapper.map(account, -185_000_000, planToday, depositExpanded = false, rule = null) as CardPlan.Loan).note

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is given EXPECT loan plan carries it`() {
        // Prepare
        val rule = LoanRuleUi(ruleId, "Регулярная")

        // Do
        val actual = (CardPlanMapper.map(loan, -185_000_000, planToday, depositExpanded = false, rule = rule) as CardPlan.Loan).rule

        // Check
        assertEquals(rule, actual)
    }

    @Test
    fun `WHEN a transfer to the loan exists EXPECT rule text with source and day`() {
        // Prepare
        val expected = LoanRuleUi(ruleId, "Регулярная «Автокредит» со счёта «Карта Ameria», 20-го")

        // Do
        val actual = CardPlanMapper.loanRule(loan.id, loan.name, listOf(transferToLoan), names, planToday)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only a transfer from the loan exists EXPECT no rule`() {
        // Prepare
        val rules = listOf(transferFromLoan)

        // Do
        val actual = CardPlanMapper.loanRule(loan.id, loan.name, rules, names, planToday)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN the transfer to the loan has ended EXPECT no rule`() {
        // Prepare
        val ended = transferToLoan.copy(rule = transferToLoan.rule.copy(startDate = LocalDate(2025, 12, 20), endDate = LocalDate(2026, 6, 20)))

        // Do
        val actual = CardPlanMapper.loanRule(loan.id, loan.name, listOf(ended), names, planToday)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN the transfer to the loan ended by count EXPECT no rule`() {
        // Prepare
        val counted = transferToLoan.copy(rule = transferToLoan.rule.copy(startDate = LocalDate(2026, 1, 20), count = 3))

        // Do
        val actual = CardPlanMapper.loanRule(loan.id, loan.name, listOf(counted), names, planToday)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN every payment is in the past EXPECT no next payment`() {
        // Prepare
        val expected = false

        // Do
        val actual = (CardPlanMapper.map(loan, -185_000_000, LocalDate(2035, 1, 1), depositExpanded = false, rule = null) as CardPlan.Loan).hasNext

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a payment is ahead EXPECT next payment`() {
        // Prepare
        val expected = true

        // Do
        val actual = (CardPlanMapper.map(loan, -185_000_000, planToday, depositExpanded = false, rule = null) as CardPlan.Loan).hasNext

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the transfer to the loan has an end date in the past but no occurrences EXPECT no rule`() {
        // Prepare
        val ended = transferToLoan.copy(rule = RecurrenceRule(LocalDate(2026, 6, 20), LocalDate(2026, 6, 25), PeriodUnit.MONTH, 1, monthDay = 10))

        // Do
        val actual = CardPlanMapper.loanRule(loan.id, loan.name, listOf(ended), names, planToday)

        // Check
        assertNull(actual)
    }
}
