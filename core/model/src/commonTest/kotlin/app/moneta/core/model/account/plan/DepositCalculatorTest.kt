package app.moneta.core.model.account.plan

import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.FixedDecimal
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val today = LocalDate(2026, 12, 1)
private const val balance = 200_000_000L

private val capitalizedMonthly = LoanTerms(
    interestRatePercent = FixedDecimal.parse("9"),
    startDate = LocalDate(2025, 6, 15),
    periodCount = 24,
    periodUnit = PeriodUnit.MONTH,
    capitalization = true,
    payoffStep = 1,
    payoffUnit = PeriodUnit.MONTH,
)
private val plainMonthly = capitalizedMonthly.copy(capitalization = false)
private val atEnd = capitalizedMonthly.copy(payoffStep = null, payoffUnit = null)
private val endOfMonth = capitalizedMonthly.copy(startDate = LocalDate(2026, 1, 31), periodCount = null, periodUnit = null)

class DepositCalculatorTest {

    @Test
    fun `WHEN capitalized deposit accrued EXPECT interest on growing balance`() {
        // Prepare
        // 0,75 % a month: 2 000 000 -> 15 000,00; 2 015 000 -> 15 112,50;
        // 2 030 112,50 -> 15 225,84375 -> 15 225,84; 2 045 338,34 -> 15 340,03755 -> 15 340,04
        val expected = listOf(
            DepositAccrual(LocalDate(2026, 12, 15), 1_500_000, 201_500_000),
            DepositAccrual(LocalDate(2027, 1, 15), 1_511_250, 203_011_250),
            DepositAccrual(LocalDate(2027, 2, 15), 1_522_584, 204_533_834),
            DepositAccrual(LocalDate(2027, 3, 15), 1_534_004, 206_067_838),
        )

        // Do
        val actual = accruals(balance, capitalizedMonthly, today, limit = 4)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit without capitalization accrued EXPECT fixed interest and balance`() {
        // Prepare
        // 2 000 000 * 0,75 % = 15 000,00 every month
        val expected = listOf(
            DepositAccrual(LocalDate(2026, 12, 15), 1_500_000, balance),
            DepositAccrual(LocalDate(2027, 1, 15), 1_500_000, balance),
            DepositAccrual(LocalDate(2027, 2, 15), 1_500_000, balance),
        )

        // Do
        val actual = accruals(balance, plainMonthly, today, limit = 3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN end date set EXPECT last accrual on end date`() {
        // Prepare
        val expected = LocalDate(2027, 6, 15)

        // Do
        val actual = accrualDates(capitalizedMonthly, today, limit = null).last()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN end date set EXPECT seven dates from December to June`() {
        // Prepare
        val expected = 7

        // Do
        val actual = accrualDates(capitalizedMonthly, today, limit = null).size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN limit given EXPECT at most limit dates`() {
        // Prepare
        val expected = listOf(LocalDate(2026, 12, 15), LocalDate(2027, 1, 15))

        // Do
        val actual = accrualDates(capitalizedMonthly, today, limit = 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no end date and no limit EXPECT 120 dates`() {
        // Prepare
        val expected = 120

        // Do
        val actual = accrualDates(endOfMonth, LocalDate(2026, 1, 1), limit = null).size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payoff at end of term EXPECT one row with simple interest`() {
        // Prepare
        // 730 days: 200 000 000 * 9 * 730 / 36500 = 36 000 000 (360 000,00)
        val expected = listOf(DepositAccrual(LocalDate(2027, 6, 15), 36_000_000, 236_000_000))

        // Do
        val actual = accruals(balance, atEnd, today, limit = null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN end of term already passed EXPECT no rows`() {
        // Prepare
        val expected = emptyList<DepositAccrual>()

        // Do
        val actual = accruals(balance, atEnd, LocalDate(2027, 6, 15), limit = null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payoff day is 31st EXPECT dates clipped to month end from start date`() {
        // Prepare
        val expected = listOf(LocalDate(2026, 2, 28), LocalDate(2026, 3, 31), LocalDate(2026, 4, 30))

        // Do
        val actual = accrualDates(endOfMonth, LocalDate(2026, 1, 31), limit = 3)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payoff at end of term without capitalization EXPECT balance includes interest`() {
        // Prepare
        // 730 days: 36 000 000 minor of interest is paid at the end, so the balance becomes 236 000 000
        val terms = atEnd.copy(capitalization = false)
        val expected = listOf(DepositAccrual(LocalDate(2027, 6, 15), 36_000_000, 236_000_000))

        // Do
        val actual = accruals(balance, terms, today, limit = null)

        // Check
        assertEquals(expected, actual)
    }
}
