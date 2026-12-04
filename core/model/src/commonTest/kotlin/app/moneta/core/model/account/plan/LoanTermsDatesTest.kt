package app.moneta.core.model.account.plan

import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.FixedDecimal
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val twoYears = LoanTerms(
    interestRatePercent = FixedDecimal.parse("9"),
    startDate = LocalDate(2025, 6, 15),
    periodCount = 24,
    periodUnit = PeriodUnit.MONTH,
    capitalization = true,
    payoffStep = 1,
    payoffUnit = PeriodUnit.MONTH,
)

class LoanTermsDatesTest {

    @Test
    fun `WHEN term in months EXPECT end date months later`() {
        // Prepare
        val expected = LocalDate(2027, 6, 15)

        // Do
        val actual = twoYears.endDate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN term in weeks EXPECT end date weeks later`() {
        // Prepare
        val terms = twoYears.copy(periodCount = 2, periodUnit = PeriodUnit.WEEK)
        val expected = LocalDate(2025, 6, 29)

        // Do
        val actual = terms.endDate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN term in years EXPECT end date years later`() {
        // Prepare
        val terms = twoYears.copy(periodCount = 3, periodUnit = PeriodUnit.YEAR)
        val expected = LocalDate(2028, 6, 15)

        // Do
        val actual = terms.endDate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN term missing EXPECT no end date`() {
        // Prepare
        val terms = twoYears.copy(periodCount = null, periodUnit = null)
        val expected: LocalDate? = null

        // Do
        val actual = terms.endDate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN term in years EXPECT months multiplied`() {
        // Prepare
        val terms = twoYears.copy(periodCount = 3, periodUnit = PeriodUnit.YEAR)
        val expected = 36

        // Do
        val actual = terms.termMonths()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN term in days EXPECT no months`() {
        // Prepare
        val terms = twoYears.copy(periodCount = 90, periodUnit = PeriodUnit.DAY)
        val expected: Int? = null

        // Do
        val actual = terms.termMonths()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN end date on same day of month EXPECT term in months`() {
        // Prepare
        val expected = twoYears.copy(periodCount = 18, periodUnit = PeriodUnit.MONTH)

        // Do
        val actual = twoYears.withEndDate(LocalDate(2026, 12, 15))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN end date is clipped month end EXPECT term in months`() {
        // Prepare
        val terms = twoYears.copy(startDate = LocalDate(2026, 1, 31))
        val expected = terms.copy(periodCount = 1, periodUnit = PeriodUnit.MONTH)

        // Do
        val actual = terms.withEndDate(LocalDate(2026, 2, 28))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN end date on another day of month EXPECT term in days`() {
        // Prepare
        val expected = twoYears.copy(periodCount = 35, periodUnit = PeriodUnit.DAY)

        // Do
        val actual = twoYears.withEndDate(LocalDate(2025, 7, 20))

        // Check
        assertEquals(expected, actual)
    }
}
