package app.moneta.core.analytics.report

import app.moneta.core.analytics.AMD
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.AnalyticsWarning
import app.moneta.core.analytics.USD
import app.moneta.core.analytics.baseInput
import app.moneta.core.analytics.card
import app.moneta.core.analytics.cardAccount
import app.moneta.core.analytics.cash
import app.moneta.core.analytics.cashAccount
import app.moneta.core.analytics.depositAccount
import app.moneta.core.analytics.loanAccount
import app.moneta.core.analytics.meta
import app.moneta.core.analytics.operationTemplate
import app.moneta.core.analytics.salary
import app.moneta.core.analytics.today
import app.moneta.core.analytics.usdCard
import app.moneta.core.analytics.usdCardAccount
import app.moneta.core.analytics.usdRateNovember1
import app.moneta.core.analytics.usdRateNovember10
import app.moneta.core.budget.RateTable
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.ExchangeRateId
import app.moneta.core.model.rate.RateSource
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))
private val counterparty = PayeeId(Uuid.fromLongs(0, 41))

private val octoberIncome = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1301)), date = LocalDate(2026, 10, 10), details = OperationDetails.Income(card, 1_000_000, salary, null),
)
private val novemberIncome = octoberIncome.copy(
    id = OperationId(Uuid.fromLongs(0, 1302)), date = LocalDate(2026, 11, 10), details = OperationDetails.Income(card, 400_000, salary, null),
)
private val futureExpense = octoberIncome.copy(
    id = OperationId(Uuid.fromLongs(0, 1303)), date = LocalDate(2026, 11, 25), details = OperationDetails.Expense(card, 300_000, null, null),
)
private val debtGiven = octoberIncome.copy(
    id = OperationId(Uuid.fromLongs(0, 1304)), date = LocalDate(2026, 10, 12),
    details = OperationDetails.Debt(card, 500_000, DebtDirection.GIVEN, counterparty),
)
private val debtReceived = octoberIncome.copy(
    id = OperationId(Uuid.fromLongs(0, 1305)), date = LocalDate(2026, 10, 13),
    details = OperationDetails.Debt(cash, 200_000, DebtDirection.RECEIVED, counterparty),
)

private val usdRateOctober = ExchangeRate(
    ExchangeRateId(Uuid.fromLongs(0, 303)), LocalDate(2026, 10, 1), USD, AMD, FixedDecimal.parse("390"), RateSource.CBA, meta,
)

private val lateCard = cardAccount.copy(startBalance = Money(100_000, AMD), startDate = LocalDate(2026, 10, 15))
private val dollarCard = usdCardAccount.copy(startBalance = Money(10_000, USD))
private val savedDeposit = depositAccount.copy(startBalance = Money(1_000_000, AMD))
private val mortgage = loanAccount.copy(startBalance = Money(-500_000, AMD))

class CapitalReportTest {
    @Test
    fun `WHEN account opened later EXPECT it counted only from its start date`() {
        // Prepare
        val expected = listOf(0L, 100_000L, 100_000L)

        // Do
        val report = AnalyticsBook.build(baseInput.copy(accounts = listOf(lateCard))).capital(november, months = 3)
        val actual = report.points.map { it.total.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dollar account in two months EXPECT each month at the rate of its date`() {
        // Prepare
        val expected = listOf(3_900_000L, 4_100_000L)

        // Do
        val input = baseInput.copy(
            accounts = listOf(dollarCard), rates = RateTable(listOf(usdRateOctober, usdRateNovember1, usdRateNovember10), AMD),
        )
        val actual = AnalyticsBook.build(input).capital(november, months = 2).points.map { it.total.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt given and debt received EXPECT their balance in debts`() {
        // Prepare
        val expected = Money(300_000, AMD)

        // Do
        val input = baseInput.copy(accounts = listOf(cardAccount, cashAccount), operations = listOf(debtGiven, debtReceived))
        val actual = AnalyticsBook.build(input).capital(november).composition.debts

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt given EXPECT capital not lowered by it`() {
        // Prepare
        val expected = Money(1_000_000, AMD)

        // Do
        val input = baseInput.copy(accounts = listOf(cardAccount), operations = listOf(octoberIncome, debtGiven))
        val actual = AnalyticsBook.build(input).capital(november).total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan has negative balance EXPECT it in loans and in the total`() {
        // Prepare
        val expected = Triple(listOf(Money(-500_000, AMD)), Money(500_000, AMD), Money(1_000_000, AMD))

        // Do
        val input = baseInput.copy(accounts = listOf(mortgage, savedDeposit))
        val report = AnalyticsBook.build(input).capital(november)
        val actual = Triple(report.composition.loans.map { it.amount }, report.total, report.composition.offBudget.single().amount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is dated after today EXPECT current point unchanged`() {
        // Prepare
        val expected = Money(1_000_000, AMD)

        // Do
        val input = baseInput.copy(accounts = listOf(cardAccount), operations = listOf(octoberIncome, futureExpense))
        val actual = AnalyticsBook.build(input).capital(november).total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has no rate EXPECT it left out with a warning`() {
        // Prepare
        val expected = Pair(
            Money(0, AMD),
            listOf<AnalyticsWarning>(
                AnalyticsWarning.MissingBalanceRate(usdCard, LocalDate(2026, 10, 31), USD),
                AnalyticsWarning.MissingBalanceRate(usdCard, today, USD),
            ),
        )

        // Do
        val input = baseInput.copy(accounts = listOf(dollarCard), rates = RateTable(emptyList(), AMD))
        val report = AnalyticsBook.build(input).capital(november, months = 1)
        val actual = Pair(report.total, report.warnings)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate is missing only before the window EXPECT warning about that date`() {
        // Prepare
        val expected = listOf<AnalyticsWarning>(AnalyticsWarning.MissingBalanceRate(usdCard, LocalDate(2026, 9, 30), USD))

        // Do
        val input = baseInput.copy(
            accounts = listOf(dollarCard), rates = RateTable(listOf(usdRateOctober, usdRateNovember1, usdRateNovember10), AMD),
        )
        val actual = AnalyticsBook.build(input).capital(november, months = 2).warnings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month has income EXPECT change since month start equal to it`() {
        // Prepare
        val expected = Money(400_000, AMD)

        // Do
        val input = baseInput.copy(accounts = listOf(cardAccount), operations = listOf(octoberIncome, novemberIncome))
        val actual = AnalyticsBook.build(input).capital(november).changeSinceMonthStart

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a budget account has zero balance EXPECT it still counted among budget accounts`() {
        // Prepare
        val expected = 2

        // Do
        val input = baseInput.copy(accounts = listOf(cardAccount, cashAccount), operations = listOf(octoberIncome))
        val actual = AnalyticsBook.build(input).capital(november).composition.budgetAccounts.count

        // Check
        assertEquals(expected, actual)
    }
}
