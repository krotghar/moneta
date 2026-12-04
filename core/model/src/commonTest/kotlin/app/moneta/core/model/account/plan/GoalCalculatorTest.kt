package app.moneta.core.model.account.plan

import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.FixedDecimal
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val goalToJune = AccountGoal(300_000_000, LocalDate(2027, 6, 15))
private val goalWithoutDate = AccountGoal(300_000_000, null)
private val december = LocalDate(2026, 12, 1)
private val capitalizedDeposit = LoanTerms(
    interestRatePercent = FixedDecimal.parse("9"),
    startDate = LocalDate(2025, 6, 15),
    periodCount = 24,
    periodUnit = PeriodUnit.MONTH,
    capitalization = true,
    payoffStep = 1,
    payoffUnit = PeriodUnit.MONTH,
)
private const val THOUSAND = 100_000L

class GoalCalculatorTest {

    @Test
    fun `WHEN two thirds saved EXPECT 67 percent`() {
        // Prepare
        val expected = GoalProgress(67, 100_000_000, false)

        // Do
        val actual = progress(200_000_000, goalToJune)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN almost reached EXPECT 99 not 100`() {
        // Prepare
        // 2 995 000 / 3 000 000 = 99,83 % rounds to 100, but the goal is not reached
        val expected = GoalProgress(99, 500_000, false)

        // Do
        val actual = progress(299_500_000, goalToJune)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balance exceeds goal EXPECT 100 and reached`() {
        // Prepare
        val expected = GoalProgress(100, 0, true)

        // Do
        val actual = progress(350_000_000, goalToJune)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balance negative EXPECT zero percent`() {
        // Prepare
        val expected = GoalProgress(0, 310_000_000, false)

        // Do
        val actual = progress(-10_000_000, goalToJune)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN day of target is later in month EXPECT whole months difference`() {
        // Prepare
        val expected = 6

        // Do
        val actual = monthsUntil(december, LocalDate(2027, 6, 15))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN day of target is earlier in month EXPECT one month less`() {
        // Prepare
        val expected = 5

        // Do
        val actual = monthsUntil(LocalDate(2026, 12, 20), LocalDate(2027, 6, 15))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit capitalizes EXPECT contribution with interest rounded up`() {
        // Prepare
        // r = 0,75 %, q = 1,0075^6 = 1,045852235; C = (3 000 000 - 2 000 000 * q) * r / (q - 1) = 148 568,91 -> 149 000
        val expected = 14_900_000L

        // Do
        val actual = monthlyContributionMinor(200_000_000, goalToJune, december, capitalizedDeposit, THOUSAND)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no interest EXPECT difference spread over months rounded up`() {
        // Prepare
        // (3 000 000 - 2 000 000) / 6 = 166 666,67 -> 167 000
        val expected = 16_700_000L

        // Do
        val actual = monthlyContributionMinor(200_000_000, goalToJune, december, null, THOUSAND)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit has no capitalization EXPECT contribution without interest`() {
        // Prepare
        val terms = capitalizedDeposit.copy(capitalization = false)
        val expected = 16_700_000L

        // Do
        val actual = monthlyContributionMinor(200_000_000, goalToJune, december, terms, THOUSAND)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal has no date EXPECT no contribution`() {
        // Prepare
        val expected: Long? = null

        // Do
        val actual = monthlyContributionMinor(200_000_000, goalWithoutDate, december, null, THOUSAND)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal date passed EXPECT no contribution`() {
        // Prepare
        val expected: Long? = null

        // Do
        val actual = monthlyContributionMinor(200_000_000, goalToJune, LocalDate(2027, 7, 1), null, THOUSAND)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal reached EXPECT no contribution`() {
        // Prepare
        val expected: Long? = null

        // Do
        val actual = monthlyContributionMinor(300_000_000, goalToJune, december, null, THOUSAND)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN interest alone reaches goal EXPECT zero contribution`() {
        // Prepare
        // 2 990 000 * 1,0075^6 = 3 127 097 exceeds 3 000 000 with no contribution
        val expected = 0L

        // Do
        val actual = monthlyContributionMinor(299_000_000, goalToJune, december, capitalizedDeposit, THOUSAND)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balance is huge against tiny goal EXPECT 100 without overflow`() {
        // Prepare
        // goal 1,00; balance Long.MAX_VALUE: ratio is clamped to the goal before division, 100 * 1 / 1 = 100
        val expected = GoalProgress(100, 0, true)

        // Do
        val actual = progress(Long.MAX_VALUE, AccountGoal(100, null))

        // Check
        assertEquals(expected, actual)
    }
}
