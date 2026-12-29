package app.moneta.feature.accounts.schedule

import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.FixedDecimal
import app.moneta.feature.accounts.card.CardPlanMapper
import app.moneta.feature.accounts.card.LoanRowState
import app.moneta.feature.accounts.cashAmd
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.AMD
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val SEP = " ⁠"

private val loan = cashAmd.copy(
    type = AccountType.LOAN,
    name = "Автокредит",
    inBudget = false,
    loanTerms = LoanTerms(FixedDecimal.parse("14"), LocalDate(2026, 11, 20), 60, PeriodUnit.MONTH, false, null, null),
    loanPlan = LoanPlan(185_000_000, LoanPaymentKind.ANNUITY, 6_430_000),
)

class LoanScheduleMapperTest {

    @Test
    fun `WHEN loan schedule is built EXPECT title summary and first row with interest and principal`() {
        // Prepare
        val expected = Pair(
            "Автокредит · график платежей" to "14\u00A0% · аннуитет · справочно",
            LoanFullRowUi("20 дек 2026", "64${SEP}300", "21${SEP}580", "42${SEP}720", "1${SEP}807${SEP}280", LoanRowState.Next),
        )

        // Do
        val ui = LoanScheduleMapper.map(loan, LocalDate(2026, 12, 1))
        val actual = Pair(ui.title to ui.summary, ui.rows.first())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN next payment is the fifth row EXPECT scroll to two rows before it`() {
        // Prepare
        val expected = 2

        // Do
        val actual = LoanScheduleMapper.map(loan, LocalDate(2027, 3, 25)).firstVisible

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan has no term in months EXPECT note and no rows`() {
        // Prepare
        val account = loan.copy(loanTerms = loan.loanTerms!!.copy(periodUnit = PeriodUnit.DAY))
        val expected = Pair(emptyList<LoanFullRowUi>(), CardPlanMapper.NO_TERM_NOTE)

        // Do
        val ui = LoanScheduleMapper.map(account, LocalDate(2026, 12, 1))
        val actual = Pair(ui.rows, ui.note)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan has no plan and no principal EXPECT note about the amount`() {
        // Prepare
        val account = loan.copy(loanPlan = null)
        val expected = CardPlanMapper.NO_PLAN_NOTE

        // Do
        val actual = LoanScheduleMapper.map(account, LocalDate(2026, 12, 1)).note

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN differentiated loan has a manual payment EXPECT summary with manual payment`() {
        // Prepare
        val account = loan.copy(loanPlan = LoanPlan(185_000_000, LoanPaymentKind.DIFFERENTIATED, 6_430_000))
        val expected = "14\u00A0% · платёж вручную · справочно"

        // Do
        val actual = LoanScheduleMapper.map(account, LocalDate(2026, 12, 1)).summary

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN four payments are in the past EXPECT the nearest payment and the rest counted`() {
        // Prepare
        val all = LoanScheduleMapper.map(loan, LocalDate(2026, 12, 1)).rows.size
        val expected = LoanAheadUi(Money(6_430_000, AMD), day = 20, left = all - 4, even = true)

        // Do
        val actual = LoanScheduleMapper.map(loan, LocalDate(2027, 3, 25)).ahead

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every payment is in the past EXPECT nothing ahead`() {
        // Do
        val actual = LoanScheduleMapper.map(loan, LocalDate(2050, 1, 1)).ahead

        // Check
        assertNull(actual)
    }
}
