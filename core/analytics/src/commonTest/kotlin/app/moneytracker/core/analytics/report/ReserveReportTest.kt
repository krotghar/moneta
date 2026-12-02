package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AMD
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.USD
import app.moneytracker.core.analytics.baseInput
import app.moneytracker.core.analytics.card
import app.moneytracker.core.analytics.cardAccount
import app.moneytracker.core.analytics.depositAccount
import app.moneytracker.core.analytics.food
import app.moneytracker.core.analytics.meta
import app.moneytracker.core.analytics.operationTemplate
import app.moneytracker.core.analytics.usdRateNovember1
import app.moneytracker.core.analytics.usdRateNovember10
import app.moneytracker.core.analytics.usdSavingsAccount
import app.moneytracker.core.budget.RateTable
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.RateSource
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))

private val savedDeposit = depositAccount.copy(startBalance = Money(6_000_000, AMD))
private val farDeposit = depositAccount.copy(
    id = AccountId(Uuid.fromLongs(0, 7001)), name = "Far deposit", startBalance = Money(9_000_000, AMD), countInSavings = false,
)
private val richCard = cardAccount.copy(startBalance = Money(5_000_000, AMD))
private val dollarSavings = usdSavingsAccount.copy(startBalance = Money(10_000, USD))
private val usdRateOctober = ExchangeRate(
    ExchangeRateId(Uuid.fromLongs(0, 7002)), LocalDate(2026, 10, 1), USD, AMD, FixedDecimal.parse("390"), RateSource.CBA, meta,
)

private val septemberExpense = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 7101)), date = LocalDate(2026, 9, 5), details = OperationDetails.Expense(card, 100_000, food, null),
)
private val octoberExpense = septemberExpense.copy(
    id = OperationId(Uuid.fromLongs(0, 7102)), date = LocalDate(2026, 10, 5), details = OperationDetails.Expense(card, 300_000, food, null),
)
private val octoberSmallExpense = octoberExpense.copy(
    id = OperationId(Uuid.fromLongs(0, 7103)), details = OperationDetails.Expense(card, 200_000, food, null),
)
private val octoberToDeposit = octoberExpense.copy(
    id = OperationId(Uuid.fromLongs(0, 7104)), date = LocalDate(2026, 10, 6),
    details = OperationDetails.Transfer(card, 5_000_000, savedDeposit.id, 5_000_000, null),
)
private val novemberExpense = septemberExpense.copy(
    id = OperationId(Uuid.fromLongs(0, 7105)), date = LocalDate(2026, 11, 5),
)

class ReserveReportTest {
    @Test
    fun `WHEN deposit does not count in savings EXPECT it left out of the reserve`() {
        // Prepare
        val expected = Money(6_000_000, AMD)

        // Do
        val input = baseInput.copy(accounts = listOf(cardAccount, savedDeposit, farDeposit), operations = listOf(septemberExpense))
        val actual = AnalyticsBook.build(input).reserve(november).current.savings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget account has the flag EXPECT it not in the reserve`() {
        // Prepare
        val expected = Money(0, AMD)

        // Do
        val input = baseInput.copy(accounts = listOf(richCard), operations = listOf(septemberExpense))
        val actual = AnalyticsBook.build(input).reserve(november).current.savings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN history has two full months EXPECT rough reserve from them`() {
        // Prepare
        val expected = Triple(2, true, 30.0)

        // Do
        val input = baseInput.copy(accounts = listOf(cardAccount, savedDeposit), operations = listOf(septemberExpense, octoberExpense))
        val point = AnalyticsBook.build(input).reserve(november).current
        val actual = Triple(point.monthsUsed, point.isRough, point.months)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are no full months EXPECT no months of reserve`() {
        // Prepare
        val expected = Triple(0, null, null)

        // Do
        val input = baseInput.copy(accounts = listOf(cardAccount, savedDeposit), operations = listOf(novemberExpense))
        val point = AnalyticsBook.build(input).reserve(november).current
        val actual = Triple(point.monthsUsed, point.months, point.averageExpense)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dollar savings in two months EXPECT each month at its rate`() {
        // Prepare
        val expected = listOf(Money(3_900_000, AMD), Money(4_100_000, AMD))

        // Do
        val input = baseInput.copy(
            accounts = listOf(cardAccount, dollarSavings), operations = listOf(septemberExpense),
            rates = RateTable(listOf(usdRateOctober, usdRateNovember1, usdRateNovember10), AMD),
        )
        val actual = AnalyticsBook.build(input).reserve(november, months = 2).points.map { it.savings }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money moved to savings EXPECT average expense not inflated by it`() {
        // Prepare
        val expected = Money(200_000, AMD)

        // Do
        val input = baseInput.copy(accounts = listOf(cardAccount, savedDeposit), operations = listOf(octoberSmallExpense, octoberToDeposit))
        val actual = AnalyticsBook.build(input).reserve(november).current.averageExpense

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reserve of the previous month is unknown EXPECT no change`() {
        // Prepare
        val expected = null

        // Do
        val input = baseInput.copy(accounts = listOf(cardAccount, savedDeposit), operations = listOf(novemberExpense))
        val actual = AnalyticsBook.build(input).reserve(november).changeMonth

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN off-budget accounts listed EXPECT archived empty ones left out`() {
        // Prepare
        val expected = listOf(savedDeposit.id)

        // Do
        val input = baseInput.copy(accounts = listOf(cardAccount, savedDeposit, farDeposit.copy(archived = true, startBalance = Money(0, AMD))))
        val actual = AnalyticsBook.build(input).reserve(november).accounts.map { it.accountId }

        // Check
        assertEquals(expected, actual)
    }
}
