package app.moneta.core.model.account.plan

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val amd = CurrencyCode("AMD")
private val moment = Instant.fromEpochMilliseconds(1_700_000_000_000)

private val twelveMonths = LoanTerms(
    interestRatePercent = FixedDecimal.parse("12"),
    startDate = LocalDate(2026, 1, 15),
    periodCount = 12,
    periodUnit = PeriodUnit.MONTH,
    capitalization = false,
    payoffStep = null,
    payoffUnit = null,
)
private val annuityPlan = LoanPlan(100_000_000, LoanPaymentKind.ANNUITY, null)
private val differentiatedPlan = LoanPlan(120_000_000, LoanPaymentKind.DIFFERENTIATED, null)
private val carTerms = LoanTerms(
    interestRatePercent = FixedDecimal.parse("14"),
    startDate = LocalDate(2024, 10, 20),
    periodCount = 60,
    periodUnit = PeriodUnit.MONTH,
    capitalization = false,
    payoffStep = null,
    payoffUnit = null,
)
private val carManualPlan = LoanPlan(300_000_000, LoanPaymentKind.ANNUITY, 6_430_000)
private val loanAccount = Account(
    id = AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000a1")),
    name = "Loan",
    type = AccountType.LOAN,
    currency = amd,
    inBudget = false,
    archived = false,
    startBalance = Money(-185_000_000, amd),
    startDate = LocalDate(2026, 11, 21),
    loanTerms = carTerms,
    externalRef = null,
    meta = RecordMeta(moment, moment, null, AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000b1"))),
)

private fun rowsOf(terms: LoanTerms, plan: LoanPlan): List<LoanRow> = (schedule(terms, plan) as LoanSchedule.Rows).rows

class LoanCalculatorTest {

    @Test
    fun `WHEN annuity payment calculated EXPECT rounded monthly payment`() {
        // Prepare
        // r = 1 %, A = P * r * 1,01^12 / (1,01^12 - 1) = 88 848,79 for P = 1 000 000
        val expected = 8_884_879L

        // Do
        val actual = annuityPaymentMinor(100_000_000, FixedDecimal.parse("12"), 12)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN long annuity payment calculated EXPECT hand calculated payment`() {
        // Prepare
        // r = 14/1200, P = 3 000 000, n = 60: A = P * r * (1+r)^60 / ((1+r)^60 - 1) = 69 804,75
        val expected = 6_980_475L

        // Do
        val actual = annuityPaymentMinor(300_000_000, FixedDecimal.parse("14"), 60)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate is zero EXPECT principal divided by months`() {
        // Prepare
        val expected = 8_333_333L

        // Do
        val actual = annuityPaymentMinor(100_000_000, FixedDecimal.parse("0"), 12)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN annuity schedule built EXPECT first two rows split into interest and principal`() {
        // Prepare
        // row 1: interest 1 000 000 * 1 % = 10 000,00; principal 88 848,79 - 10 000,00 = 78 848,79; remaining 921 151,21
        // row 2: interest 921 151,21 * 1 % = 9 211,51; principal 79 637,28; remaining 841 513,93
        val expected = listOf(
            LoanRow(1, LocalDate(2026, 2, 15), 8_884_879, 1_000_000, 7_884_879, 92_115_121),
            LoanRow(2, LocalDate(2026, 3, 15), 8_884_879, 921_151, 7_963_728, 84_151_393),
        )

        // Do
        val actual = rowsOf(twelveMonths, annuityPlan).take(2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN annuity schedule built EXPECT last row remaining zero`() {
        // Prepare
        val expected = 0L

        // Do
        val actual = rowsOf(twelveMonths, annuityPlan).last().remainingMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN annuity schedule built EXPECT principal sum equals loan amount`() {
        // Prepare
        val expected = 100_000_000L

        // Do
        val actual = rowsOf(twelveMonths, annuityPlan).sumOf { it.principalMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN differentiated schedule built EXPECT principal equal and payments decreasing`() {
        // Prepare
        // principal 1 200 000 / 12 = 100 000; interest 1 % of remaining: 12 000, 11 000, ..., 1 000
        val expected = listOf(
            11_200_000L, 11_100_000L, 11_000_000L, 10_900_000L, 10_800_000L, 10_700_000L,
            10_600_000L, 10_500_000L, 10_400_000L, 10_300_000L, 10_200_000L, 10_100_000L,
        )

        // Do
        val actual = rowsOf(twelveMonths, differentiatedPlan).map { it.paymentMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN differentiated schedule built EXPECT interest sum from hand calculation`() {
        // Prepare
        // 1 % * 100 000 * (12 + 11 + ... + 1) = 1 % * 100 000 * 78 = 78 000
        val expected = 7_800_000L

        // Do
        val actual = rowsOf(twelveMonths, differentiatedPlan).sumOf { it.interestMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual payment set EXPECT first two rows from hand calculation`() {
        // Prepare
        // r = 14/1200; row 1: 1 850 000 * r = 21 583,33; principal 64 300 - 21 583,33 = 42 716,67; remaining 1 807 283,33
        // row 2: 1 807 283,33 * r = 21 084,97; principal 43 215,03; remaining 1 764 068,30
        val plan = LoanPlan(185_000_000, LoanPaymentKind.ANNUITY, 6_430_000)
        val expected = listOf(
            LoanRow(1, LocalDate(2024, 11, 20), 6_430_000, 2_158_333, 4_271_667, 180_728_333),
            LoanRow(2, LocalDate(2024, 12, 20), 6_430_000, 2_108_497, 4_321_503, 176_406_830),
        )

        // Do
        val actual = rowsOf(carTerms, plan).take(2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual payment not above interest EXPECT payment below interest`() {
        // Prepare
        // first interest 10 000,00, manual payment 5 000,00
        val plan = LoanPlan(100_000_000, LoanPaymentKind.ANNUITY, 500_000)
        val expected = LoanSchedule.PaymentBelowInterest

        // Do
        val actual = schedule(twelveMonths, plan)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual payment repays before term EXPECT fewer rows and zero remaining`() {
        // Prepare
        // payment 200 000,00 on 1 000 000 at 1 % a month: row 6 is the last, interest 308,09, principal 30 809,05
        val plan = LoanPlan(100_000_000, LoanPaymentKind.ANNUITY, 20_000_000)
        val expected = LoanRow(6, LocalDate(2026, 7, 15), 3_111_714, 30_809, 3_080_905, 0)

        // Do
        val actual = rowsOf(twelveMonths, plan).last()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual payment is too small EXPECT last row pays off remainder`() {
        // Prepare
        // 3 months, payment 30 000,00: remaining before last row 959 800,00, interest 9 598,00
        val terms = twelveMonths.copy(periodCount = 3)
        val plan = LoanPlan(100_000_000, LoanPaymentKind.ANNUITY, 3_000_000)
        val expected = LoanRow(3, LocalDate(2026, 4, 15), 96_939_800, 959_800, 95_980_000, 0)

        // Do
        val actual = rowsOf(terms, plan).last()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN term unit is days EXPECT no term`() {
        // Prepare
        val terms = twelveMonths.copy(periodUnit = PeriodUnit.DAY)
        val expected = LoanSchedule.NoTerm

        // Do
        val actual = schedule(terms, annuityPlan)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN term missing EXPECT no term`() {
        // Prepare
        val terms = twelveMonths.copy(periodCount = null, periodUnit = null)
        val expected = LoanSchedule.NoTerm

        // Do
        val actual = schedule(terms, annuityPlan)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payment date counted from 31st of January EXPECT clipped to month end without drift`() {
        // Prepare
        val terms = twelveMonths.copy(startDate = LocalDate(2027, 1, 31))
        val expected = listOf(LocalDate(2027, 2, 28), LocalDate(2027, 3, 31))

        // Do
        val actual = listOf(paymentDate(terms, 1), paymentDate(terms, 2))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payment date counted in leap year EXPECT 29th of February`() {
        // Prepare
        val terms = twelveMonths.copy(startDate = LocalDate(2028, 1, 31))
        val expected = LocalDate(2028, 2, 29)

        // Do
        val actual = paymentDate(terms, 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN row date equals today EXPECT that row is next`() {
        // Prepare
        val rows = rowsOf(twelveMonths, annuityPlan)
        val expected = 1

        // Do
        val actual = rows.nextIndex(LocalDate(2026, 3, 15))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all rows are in the past EXPECT no next row`() {
        // Prepare
        val rows = rowsOf(twelveMonths, annuityPlan)
        val expected: Int? = null

        // Do
        val actual = rows.nextIndex(LocalDate(2027, 6, 1))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual payment set EXPECT effective payment is manual`() {
        // Prepare
        val expected = 6_430_000L

        // Do
        val actual = effectivePaymentMinor(carTerms, carManualPlan, LocalDate(2026, 12, 1))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN annuity without manual payment EXPECT effective payment is annuity`() {
        // Prepare
        val expected = 8_884_879L

        // Do
        val actual = effectivePaymentMinor(twelveMonths, annuityPlan, LocalDate(2026, 1, 1))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN differentiated EXPECT effective payment of next row`() {
        // Prepare
        // today after the 15 March row: next is row 3, 100 000 + 1 % * 1 000 000 = 110 000
        val expected = 11_000_000L

        // Do
        val actual = effectivePaymentMinor(twelveMonths, differentiatedPlan, LocalDate(2026, 3, 20))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN term missing for annuity EXPECT no effective payment`() {
        // Prepare
        val terms = twelveMonths.copy(periodCount = null, periodUnit = null)
        val expected: Long? = null

        // Do
        val actual = effectivePaymentMinor(terms, annuityPlan, LocalDate(2026, 1, 1))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan has plan EXPECT plan principal`() {
        // Prepare
        val account = loanAccount.copy(loanPlan = LoanPlan(300_000_000, LoanPaymentKind.ANNUITY, null))
        val expected = 300_000_000L

        // Do
        val actual = loanPrincipalMinor(account)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan has no plan EXPECT start balance magnitude`() {
        // Prepare
        val expected = 185_000_000L

        // Do
        val actual = loanPrincipalMinor(loanAccount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan has no plan and zero start balance EXPECT no principal`() {
        // Prepare
        val account = loanAccount.copy(startBalance = Money(0, amd))
        val expected: Long? = null

        // Do
        val actual = loanPrincipalMinor(account)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN part of loan repaid EXPECT paid amount and percent`() {
        // Prepare
        // paid 3 000 000 - 1 850 000 = 1 150 000; 1 150 / 3 000 = 38,33 %
        val expected = LoanProgress(185_000_000, 115_000_000, 300_000_000, 38)

        // Do
        val actual = loanProgress(-185_000_000, 300_000_000)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN balance positive EXPECT loan fully repaid`() {
        // Prepare
        val expected = LoanProgress(0, 300_000_000, 300_000_000, 100)

        // Do
        val actual = loanProgress(5_000_000, 300_000_000)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN almost all of loan repaid EXPECT 99 not 100`() {
        // Prepare
        // remaining 5 000,00 of 3 000 000: paid 99,83 % rounds to 100, but the loan is not repaid
        val expected = LoanProgress(500_000, 299_500_000, 300_000_000, 99)

        // Do
        val actual = loanProgress(-500_000, 300_000_000)

        // Check
        assertEquals(expected, actual)
    }
}
