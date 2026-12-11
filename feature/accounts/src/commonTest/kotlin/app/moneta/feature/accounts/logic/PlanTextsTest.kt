package app.moneta.feature.accounts.logic

import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.AMD
import app.moneta.feature.accounts.USD
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private const val SEP = " ⁠"
private const val NB = " "

private val planToday = LocalDate(2026, 12, 1)

private val depositMonthly = LoanTerms(FixedDecimal.parse("9"), LocalDate(2025, 6, 15), 24, PeriodUnit.MONTH, true, 1, PeriodUnit.MONTH)
private val loanTerms = LoanTerms(FixedDecimal.parse("14"), LocalDate(2024, 10, 20), 60, PeriodUnit.MONTH, false, null, null)
private val goalJune = AccountGoal(300_000_000, LocalDate(2027, 6, 15))

class PlanTextsTest {

    @Test
    fun `WHEN amount in drams is approximated EXPECT it rounded to ten drams`() {
        // Prepare
        val expected = Money(1_511_000, AMD)

        // Do
        val actual = approx(1_511_250, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN negative amount in drams is approximated EXPECT it rounded half away from zero`() {
        // Prepare
        val expected = Money(-2_000, AMD)

        // Do
        val actual = approx(-1_500, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount in dollars is approximated EXPECT it rounded to whole dollars`() {
        // Prepare
        val expected = Money(12_400, USD)

        // Do
        val actual = approx(12_350, USD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal step asked for drams and dollars EXPECT thousand drams and ten dollars in minor units`() {
        // Prepare
        val expected = listOf(100_000L, 1_000L)

        // Do
        val actual = listOf(goalStepMinor(AMD), goalStepMinor(USD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN approximated plain amount asked EXPECT no currency sign`() {
        // Prepare
        val expected = "1${SEP}807${SEP}280"

        // Do
        val actual = approxPlain(180_728_333, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit pays and capitalizes monthly EXPECT terms line with end date`() {
        // Prepare
        val expected = "9\u00A0% годовых · капитализация ежемесячно · до 15 июня 2027"

        // Do
        val actual = depositTermsText(depositMonthly)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit pays without capitalization EXPECT payout word`() {
        // Prepare
        val expected = "9\u00A0% годовых · выплата ежеквартально · до 15 июня 2027"

        // Do
        val actual = depositTermsText(depositMonthly.copy(capitalization = false, payoffStep = 3))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit pays at the end of the term EXPECT interest at the end`() {
        // Prepare
        val expected = "9,5\u00A0% годовых · проценты в конце срока"

        // Do
        val actual = depositTermsText(
            LoanTerms(FixedDecimal.parse("9.5"), LocalDate(2025, 6, 15), null, null, false, null, null),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN annuity loan has a manual payment EXPECT terms line with it`() {
        // Prepare
        val expected = "14\u00A0% годовых · аннуитет 64${SEP}300${NB}֏ · 20-го числа · до октября 2029"

        // Do
        val actual = loanTermsText(loanTerms, LoanPlan(300_000_000, LoanPaymentKind.ANNUITY, 6_430_000), AMD, planToday)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN differentiated loan has no manual payment EXPECT word only`() {
        // Prepare
        val expected = "14\u00A0% годовых · дифференцированный · 20-го числа · до октября 2029"

        // Do
        val actual = loanTermsText(loanTerms, LoanPlan(300_000_000, LoanPaymentKind.DIFFERENTIATED, null), AMD, planToday)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal date is within a year EXPECT title with month in dative case`() {
        // Prepare
        val expected = "Цель: 3${SEP}000${SEP}000${NB}֏ к июню"

        // Do
        val actual = goalTitle(goalJune, AMD, planToday)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal date is over a year away EXPECT title with the year`() {
        // Prepare
        val expected = "Цель: 3${SEP}000${SEP}000${NB}֏ к июню 2028"

        // Do
        val actual = goalTitle(goalJune.copy(date = LocalDate(2028, 6, 15)), AMD, planToday)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal has no date EXPECT title without date`() {
        // Prepare
        val expected = "Цель: 3${SEP}000${SEP}000${NB}֏"

        // Do
        val actual = goalTitle(goalJune.copy(date = null), AMD, planToday)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit has a goal with date EXPECT hint with monthly contribution including interest`() {
        // Prepare
        val expected = "Осталось 1${SEP}000${SEP}000${NB}֏. Чтобы успеть к 15 июня — около 149${SEP}000${NB}֏ в месяц " +
            "(с учётом процентов). Это подсказка: сама ничего не переводит."

        // Do
        val actual = goalHint(200_000_000, goalJune, AMD, depositMonthly, planToday)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has no interest EXPECT hint without brackets`() {
        // Prepare
        val expected = "Осталось 1${SEP}000${SEP}000${NB}֏. Чтобы успеть к 15 июня — около 167${SEP}000${NB}֏ в месяц. " +
            "Это подсказка: сама ничего не переводит."

        // Do
        val actual = goalHint(200_000_000, goalJune, AMD, null, planToday)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal has no date EXPECT hint with the rest only`() {
        // Prepare
        val expected = "Осталось 1${SEP}000${SEP}000${NB}֏."

        // Do
        val actual = goalHint(200_000_000, goalJune.copy(date = null), AMD, null, planToday)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal date has passed EXPECT hint that the term is over`() {
        // Prepare
        val expected = "Осталось 1${SEP}000${SEP}000${NB}֏. Срок цели прошёл."

        // Do
        val actual = goalHint(200_000_000, goalJune.copy(date = LocalDate(2026, 11, 1)), AMD, null, planToday)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN interest alone reaches the goal in time EXPECT hint that interest will do`() {
        // Prepare
        val expected = "Осталось 1${SEP}000${SEP}000${NB}֏. Проценты доведут до цели к сроку."

        // Do
        val actual = goalHint(200_000_000, goalJune.copy(date = LocalDate(2037, 6, 15)), AMD, depositMonthly, planToday)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal is reached EXPECT reached texts`() {
        // Prepare
        val expected = listOf("Цель достигнута.", "Цель достигнута")

        // Do
        val actual = listOf(
            goalHint(300_000_000, goalJune, AMD, null, planToday),
            goalStripCaption(300_000_000, goalJune, AMD),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN strip caption asked EXPECT percent and goal amount without currency`() {
        // Prepare
        val expected = "67\u00A0% из 3${SEP}000${SEP}000"

        // Do
        val actual = goalStripCaption(200_000_000, goalJune, AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit pays at the end of the term EXPECT hint without interest even with capitalization flag`() {
        // Prepare
        val expected = "Осталось 1${SEP}000${SEP}000${NB}֏. Чтобы успеть к 15 июня — около 167${SEP}000${NB}֏ в месяц. " +
            "Это подсказка: сама ничего не переводит."

        // Do
        val actual = goalHint(200_000_000, goalJune, AMD, depositMonthly.copy(payoffStep = null, payoffUnit = null), planToday)

        // Check
        assertEquals(expected, actual)
    }
}
