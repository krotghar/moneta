package app.moneta.core.analytics.report

import app.moneta.core.analytics.AMD
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsWarning
import app.moneta.core.analytics.USD
import app.moneta.core.analytics.accountsStart
import app.moneta.core.analytics.baseInput
import app.moneta.core.analytics.card
import app.moneta.core.analytics.cardAccount
import app.moneta.core.analytics.cash
import app.moneta.core.analytics.deposit
import app.moneta.core.analytics.food
import app.moneta.core.analytics.operationTemplate
import app.moneta.core.analytics.salary
import app.moneta.core.analytics.today
import app.moneta.core.analytics.usdCard
import app.moneta.core.analytics.usdCardAccount
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val november1 = LocalDate(2026, 11, 1)
private val november11 = LocalDate(2026, 11, 11)

private val salaryNovember1 = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 9501)), date = november1, details = OperationDetails.Income(card, 100_000, salary, null),
)
private val salaryNovember11 = salaryNovember1.copy(id = OperationId(Uuid.fromLongs(0, 9502)), date = november11)
private val salaryNovember12 = salaryNovember1.copy(id = OperationId(Uuid.fromLongs(0, 9503)), date = LocalDate(2026, 11, 12))
private val salaryNovember1Big = salaryNovember1.copy(
    id = OperationId(Uuid.fromLongs(0, 9504)), details = OperationDetails.Income(card, 200_000, salary, null),
)
private val smallSalaryNovember1 = salaryNovember1.copy(
    id = OperationId(Uuid.fromLongs(0, 9512)), details = OperationDetails.Income(card, 60_000, salary, null),
)
private val salaryOctober1 = salaryNovember1.copy(id = OperationId(Uuid.fromLongs(0, 9505)), date = LocalDate(2026, 10, 1))
private val refundNovember11 = salaryNovember1.copy(
    id = OperationId(Uuid.fromLongs(0, 9506)), date = november11, details = OperationDetails.Income(card, 100_000, food, null),
)
private val usdSalaryNovember1 = salaryNovember1.copy(
    id = OperationId(Uuid.fromLongs(0, 9507)), details = OperationDetails.Income(usdCard, 10_000, salary, null),
)
private val bigSalaryNovember11 = salaryNovember1.copy(
    id = OperationId(Uuid.fromLongs(0, 9508)), date = november11, details = OperationDetails.Income(card, 4_000_000, salary, null),
)
private val cardToCashNovember11 = salaryNovember1.copy(
    id = OperationId(Uuid.fromLongs(0, 9509)), date = november11, details = OperationDetails.Transfer(card, 100_000, cash, 100_000, null),
)
private val cardToDepositNovember11 = salaryNovember1.copy(
    id = OperationId(Uuid.fromLongs(0, 9510)), date = november11, details = OperationDetails.Transfer(card, 100_000, deposit, 100_000, null),
)
private val depositToCardNovember11 = salaryNovember1.copy(
    id = OperationId(Uuid.fromLongs(0, 9511)), date = november11, details = OperationDetails.Transfer(deposit, 100_000, card, 100_000, null),
)

/** Ten expenses of 10 000 minor units on the card. */
private val tenSpendsNovember18 = List(10) { i ->
    operationTemplate.copy(
        id = OperationId(Uuid.fromLongs(0, 9600L + i)), date = today, details = OperationDetails.Expense(card, 10_000, food, null),
    )
}
private val tenSpendsNovember11 = tenSpendsNovember18.mapIndexed { i, it -> it.copy(id = OperationId(Uuid.fromLongs(0, 9620L + i)), date = november11) }
private val tenSpendsNovember1 = tenSpendsNovember18.mapIndexed { i, it -> it.copy(id = OperationId(Uuid.fromLongs(0, 9640L + i)), date = november1) }
private val tenSpendsOctober18 = tenSpendsNovember18.mapIndexed { i, it ->
    it.copy(id = OperationId(Uuid.fromLongs(0, 9660L + i)), date = LocalDate(2026, 10, 18))
}
private val tenCashSpendsNovember18 = tenSpendsNovember18.mapIndexed { i, it ->
    it.copy(id = OperationId(Uuid.fromLongs(0, 9680L + i)), details = OperationDetails.Expense(cash, 10_000, food, null))
}
private val tenBigSpendsNovember18 = tenSpendsNovember18.mapIndexed { i, it ->
    it.copy(id = OperationId(Uuid.fromLongs(0, 9700L + i)), details = OperationDetails.Expense(card, 400_000, food, null))
}

class AgeOfMoneyReportTest {
    @Test
    fun `WHEN two inflows before the spends EXPECT the oldest money spent first`() {
        // Prepare
        val expected = 17

        // Do
        val input = baseInput.copy(operations = listOf(salaryNovember1, salaryNovember11) + tenSpendsNovember18)
        val actual = AnalyticsBook.build(input).ageOfMoney().current.days

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fewer than ten spends EXPECT no value`() {
        // Prepare
        val expected: Int? = null

        // Do
        val input = baseInput.copy(operations = listOf(salaryNovember1) + tenSpendsNovember18.drop(1))
        val actual = AnalyticsBook.build(input).ageOfMoney().current.days

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spends exceed the money EXPECT the next inflow pays them off before joining the queue`() {
        // Prepare
        val expected = 6

        // Do
        val input = baseInput.copy(operations = tenSpendsNovember1 + listOf(salaryNovember11, salaryNovember12) + tenSpendsNovember18)
        val actual = AnalyticsBook.build(input).ageOfMoney().current.days

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spends exceed the money EXPECT the uncovered part counted as zero days`() {
        // Prepare
        val expected = 10

        // Do
        val input = baseInput.copy(operations = listOf(smallSalaryNovember1) + tenSpendsNovember18)
        val actual = AnalyticsBook.build(input).ageOfMoney().current.days

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money moves between budget accounts EXPECT the queue keeps its dates`() {
        // Prepare
        val expected = 17

        // Do
        val input = baseInput.copy(operations = listOf(salaryNovember1, cardToCashNovember11) + tenCashSpendsNovember18)
        val actual = AnalyticsBook.build(input).ageOfMoney().current.days

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money moves to an off-budget account EXPECT it counts as a spend`() {
        // Prepare
        val expected = 16

        // Do
        val input = baseInput.copy(
            operations = listOf(salaryNovember1Big, cardToDepositNovember11) + tenSpendsNovember18.drop(1),
        )
        val actual = AnalyticsBook.build(input).ageOfMoney().current.days

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money comes back from an off-budget account EXPECT it joins the queue on that day`() {
        // Prepare
        val expected = 7

        // Do
        val input = baseInput.copy(operations = listOf(depositToCardNovember11) + tenSpendsNovember18)
        val actual = AnalyticsBook.build(input).ageOfMoney().current.days

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a refund comes in EXPECT it joins the queue on that day`() {
        // Prepare
        val expected = 7

        // Do
        val input = baseInput.copy(operations = listOf(refundNovember11) + tenSpendsNovember18)
        val actual = AnalyticsBook.build(input).ageOfMoney().current.days

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an inflow is in another currency EXPECT it joins the queue in the main currency`() {
        // Prepare
        val expected = 17

        // Do
        val input = baseInput.copy(operations = listOf(usdSalaryNovember1, bigSalaryNovember11) + tenBigSpendsNovember18)
        val actual = AnalyticsBook.build(input).ageOfMoney().current.days

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a budget account has a start balance EXPECT it is an inflow on the start date`() {
        // Prepare
        val expected = 321

        // Do
        val input = baseInput.copy(
            accounts = listOf(cardAccount.copy(startBalance = Money(100_000, AMD))),
            operations = tenSpendsNovember18,
        )
        val actual = AnalyticsBook.build(input).ageOfMoney().current.days

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a budget account has a negative start balance EXPECT it takes the oldest money`() {
        // Prepare
        val expected = 13

        // Do
        val input = baseInput.copy(
            accounts = listOf(cardAccount.copy(startBalance = Money(-40_000, AMD), startDate = november11)),
            operations = listOf(salaryNovember1, salaryNovember12) + tenSpendsNovember18,
        )
        val actual = AnalyticsBook.build(input).ageOfMoney().current.days

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a start balance has no rate on its start date EXPECT a missing balance rate warning`() {
        // Prepare
        val expected = listOf(AnalyticsWarning.MissingBalanceRate(usdCard, accountsStart, USD))

        // Do
        val input = baseInput.copy(accounts = listOf(cardAccount, usdCardAccount.copy(startBalance = Money(10_000, USD))))
        val actual = AnalyticsBook.build(input).ageOfMoney().warnings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the age fell since a month ago EXPECT a negative change`() {
        // Prepare
        val expected = -7

        // Do
        val input = baseInput.copy(operations = listOf(salaryOctober1, salaryNovember1) + tenSpendsOctober18 + tenSpendsNovember11)
        val actual = AnalyticsBook.build(input).ageOfMoney().changeMonth

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the report is built EXPECT the last points at the month end and today`() {
        // Prepare
        val expected = listOf(
            AgeOfMoneyPoint(YearMonth(2026, 9), LocalDate(2026, 9, 30), null),
            AgeOfMoneyPoint(YearMonth(2026, 10), LocalDate(2026, 10, 31), 17),
            AgeOfMoneyPoint(YearMonth(2026, 11), today, 10),
        )

        // Do
        val input = baseInput.copy(operations = listOf(salaryOctober1, salaryNovember1) + tenSpendsOctober18 + tenSpendsNovember11)
        val actual = AnalyticsBook.build(input).ageOfMoney().points.takeLast(3)

        // Check
        assertEquals(expected, actual)
    }
}
