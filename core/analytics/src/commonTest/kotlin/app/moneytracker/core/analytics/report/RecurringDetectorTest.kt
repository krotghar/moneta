package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AMD
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.RecurringMark
import app.moneytracker.core.analytics.USD
import app.moneytracker.core.analytics.baseInput
import app.moneytracker.core.analytics.cafe
import app.moneytracker.core.analytics.card
import app.moneytracker.core.analytics.deposit
import app.moneytracker.core.analytics.meta
import app.moneytracker.core.analytics.operationTemplate
import app.moneytracker.core.analytics.usdCard
import app.moneytracker.core.budget.RateTable
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.analytics.usdRateNovember10
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.recurring.RecurrenceRule
import app.moneytracker.core.model.recurring.RecurringOperation
import app.moneytracker.core.model.recurring.RecurringOperationId
import app.moneytracker.core.model.recurring.RecurringOperationInput
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val subscription = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 2001)), date = LocalDate(2026, 8, 10),
    details = OperationDetails.Expense(card, 1_000_000, cafe, null),
)
private fun at(n: Long, date: LocalDate, amount: Long = 1_000_000, comment: String? = null, accountId: AccountId = card) =
    subscription.copy(
        id = OperationId(Uuid.fromLongs(0, 2000 + n)), date = date,
        details = OperationDetails.Expense(accountId, amount, cafe, null), comment = comment,
    )

private val monthly = listOf(
    at(1, LocalDate(2026, 8, 10)), at(2, LocalDate(2026, 9, 10)), at(3, LocalDate(2026, 10, 10)),
)
private val twoPayments = monthly.take(2)
private val gapOf35Days = listOf(at(11, LocalDate(2026, 8, 1)), at(12, LocalDate(2026, 9, 5)), at(13, LocalDate(2026, 10, 10)))
private val gapOf28Days = listOf(at(21, LocalDate(2026, 8, 1)), at(22, LocalDate(2026, 8, 29)), at(23, LocalDate(2026, 9, 26)))
private val weekly = listOf(at(31, LocalDate(2026, 11, 1)), at(32, LocalDate(2026, 11, 8)), at(33, LocalDate(2026, 11, 15)))
private val yearly = listOf(at(41, LocalDate(2024, 11, 10)), at(42, LocalDate(2025, 11, 10)), at(43, LocalDate(2026, 11, 10)))
private val jumpOf20Percent = listOf(
    at(51, LocalDate(2026, 8, 10)), at(52, LocalDate(2026, 9, 10)), at(53, LocalDate(2026, 10, 10), amount = 1_200_000),
)
private val jumpOf10Percent = listOf(
    at(61, LocalDate(2026, 8, 10)), at(62, LocalDate(2026, 9, 10)), at(63, LocalDate(2026, 10, 10), amount = 1_100_000),
)
private val dollarSubscription = listOf(
    at(71, LocalDate(2026, 7, 10), 349, accountId = usdCard), at(72, LocalDate(2026, 8, 10), 349, accountId = usdCard),
    at(73, LocalDate(2026, 9, 10), 349, accountId = usdCard), at(74, LocalDate(2026, 10, 10), 399, accountId = usdCard),
)
private val growingAmounts = listOf(
    at(81, LocalDate(2026, 8, 10)), at(82, LocalDate(2026, 9, 10), amount = 1_100_000), at(83, LocalDate(2026, 10, 10), amount = 1_200_000),
)
private val netflix = listOf(
    at(91, LocalDate(2026, 8, 10), comment = "Netflix"), at(92, LocalDate(2026, 9, 10), comment = " netflix "), at(93, LocalDate(2026, 10, 10), comment = "NETFLIX"),
)
private val spotify = listOf(
    at(94, LocalDate(2026, 8, 10), comment = "Spotify"), at(95, LocalDate(2026, 9, 10), comment = "Spotify"), at(96, LocalDate(2026, 10, 10), comment = "Spotify"),
)
private val staleOnes = listOf(at(101, LocalDate(2026, 5, 10)), at(102, LocalDate(2026, 6, 10)), at(103, LocalDate(2026, 7, 10)))
private val depositSubscription = monthly.map { it.copy(details = OperationDetails.Expense(deposit, 1_000_000, cafe, null)) }
private val monthlyWithRuleLink = monthly.map { it.copy(recurringOperationId = RecurringOperationId(Uuid.fromLongs(0, 9))) }

private val matchingRule = RecurringOperation(
    RecurringOperationId(Uuid.fromLongs(0, 8)), OperationDetails.Expense(card, 1_050_000, cafe, null), null,
    RecurrenceRule(LocalDate(2026, 8, 10), null, PeriodUnit.MONTH, 1), null, meta,
)

private val usdRateJuly = ExchangeRate(
    ExchangeRateId(Uuid.fromLongs(0, 304)), LocalDate(2026, 7, 1), USD, AMD, FixedDecimal.parse("380"), RateSource.CBA, meta,
)
private val dollarRates = RateTable(listOf(usdRateJuly, usdRateNovember10), AMD)

private fun reportOf(operations: List<Operation>, rules: List<RecurringOperation> = emptyList(), rates: RateTable = baseInput.rates) =
    AnalyticsBook.build(baseInput.copy(operations = operations, recurringOperations = rules, rates = rates)).recurring()

class RecurringDetectorTest {
    @Test
    fun `WHEN three monthly payments EXPECT one monthly pattern`() {
        // Prepare
        val expected = listOf(RecurrencePeriod.MONTH to 3)

        // Do
        val actual = reportOf(monthly).patterns.map { it.period to it.occurrences.size }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only two payments EXPECT no pattern`() {
        // Prepare
        val expected = emptyList<RecurringPattern>()

        // Do
        val actual = reportOf(twoPayments).patterns

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payments are 35 days apart EXPECT no pattern`() {
        // Prepare
        val expected = emptyList<RecurringPattern>()

        // Do
        val actual = reportOf(gapOf35Days).patterns

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payments are 28 days apart EXPECT monthly pattern`() {
        // Prepare
        val expected = listOf(RecurrencePeriod.MONTH)

        // Do
        val actual = reportOf(gapOf28Days).patterns.map { it.period }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payments are a week apart EXPECT weekly pattern`() {
        // Prepare
        val expected = listOf(RecurrencePeriod.WEEK)

        // Do
        val actual = reportOf(weekly).patterns.map { it.period }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payments are a year apart EXPECT yearly pattern`() {
        // Prepare
        val expected = listOf(RecurrencePeriod.YEAR)

        // Do
        val actual = reportOf(yearly).patterns.map { it.period }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount jumps by 20 percent EXPECT chain broken`() {
        // Prepare
        val expected = emptyList<RecurringPattern>()

        // Do
        val actual = reportOf(jumpOf20Percent).patterns

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount jumps by 10 percent EXPECT pattern kept`() {
        // Prepare
        val expected = 1

        // Do
        val actual = reportOf(jumpOf10Percent).patterns.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN price rises from 3,49 to 3,99 dollars EXPECT price change with its ratio and date`() {
        // Prepare
        val expected = PriceChange(Money(349, USD), Money(399, USD), 50.0 / 349, LocalDate(2026, 10, 10))

        // Do
        val actual = reportOf(dollarSubscription, rates = dollarRates).patterns.single().priceChange

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last three amounts differ EXPECT amount varies`() {
        // Prepare
        val expected = true

        // Do
        val actual = reportOf(growingAmounts).patterns.single().amountVaries

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two subscriptions differ by comment EXPECT two patterns with different keys`() {
        // Prepare
        val expected = 2

        // Do
        val actual = reportOf(netflix + spotify).patterns.map { it.key }.toSet().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recurring rule has the same category amount and period EXPECT pattern regular with the rule`() {
        // Prepare
        val expected = Pair(true, matchingRule.id)

        // Do
        val pattern = reportOf(monthly, listOf(matchingRule)).patterns.single()
        val actual = Pair(pattern.isRegular, pattern.ruleId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payments came from a rule EXPECT pattern regular with that rule`() {
        // Prepare
        val expected = Pair(true, RecurringOperationId(Uuid.fromLongs(0, 9)))

        // Do
        val pattern = reportOf(monthlyWithRuleLink).patterns.single()
        val actual = Pair(pattern.isRegular, pattern.ruleId)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pattern key hidden EXPECT it among hidden and its payments not marked as detected`() {
        // Prepare
        val key = reportOf(monthly).patterns.single().key
        val expected = Triple(0, 1, false)

        // Do
        val book = AnalyticsBook.build(baseInput.copy(operations = monthly, hiddenPatterns = setOf(key)))
        val report = book.recurring()
        val actual = Triple(report.patterns.size, report.hidden.size, book.flows.any { it.recurring == RecurringMark.DETECTED })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pattern is visible EXPECT its payments marked as detected`() {
        // Prepare
        val expected = List(3) { RecurringMark.DETECTED }

        // Do
        val actual = AnalyticsBook.build(baseInput.copy(operations = monthly)).flows.map { it.recurring }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last payment is three periods old EXPECT no pattern`() {
        // Prepare
        val expected = emptyList<RecurringPattern>()

        // Do
        val actual = reportOf(staleOnes).patterns

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subscription is paid in dollars EXPECT annual cost at today's rate`() {
        // Prepare
        val expected = Money(349L * 410 * 12, AMD)

        // Do
        val actual = reportOf(dollarSubscription, rates = dollarRates).patterns.single().annualCost

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payments from off-budget account EXPECT no pattern`() {
        // Prepare
        val expected = emptyList<RecurringPattern>()

        // Do
        val actual = reportOf(depositSubscription).patterns

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pattern found EXPECT form prefill for the next payment`() {
        // Prepare
        val expected = RecurringOperationInput(
            OperationDetails.Expense(card, 1_000_000, cafe, null), null,
            RecurrenceRule(LocalDate(2026, 11, 10), null, PeriodUnit.MONTH, 1),
        )

        // Do
        val actual = reportOf(monthly).patterns.single().prefill

        // Check
        assertEquals(expected, actual)
    }
}
