package app.moneta.core.analytics.report

import app.moneta.core.analytics.AMD
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.baseInput
import app.moneta.core.analytics.card
import app.moneta.core.analytics.deposit
import app.moneta.core.analytics.food
import app.moneta.core.analytics.operationTemplate
import app.moneta.core.analytics.salary
import app.moneta.core.analytics.taxi
import app.moneta.core.analytics.usdCard
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))
private val shop = PayeeId(Uuid.fromLongs(0, 1701))
private val market = PayeeId(Uuid.fromLongs(0, 1702))
private val friend = PayeeId(Uuid.fromLongs(0, 1703))

private val atShopFirst = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1710)), date = LocalDate(2026, 11, 5),
    details = OperationDetails.Expense(card, 30_000, food, shop),
)
private val atShopSecond = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1711)), date = LocalDate(2026, 11, 6),
    details = OperationDetails.Expense(card, 10_000, food, shop),
)
private val atMarket = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1712)), date = LocalDate(2026, 11, 7),
    details = OperationDetails.Expense(card, 50_000, food, market),
)
private val withoutPayee = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1713)), date = LocalDate(2026, 11, 8),
    details = OperationDetails.Expense(card, 90_000, food, null),
)
private val refundFromShop = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1714)), date = LocalDate(2026, 11, 9),
    details = OperationDetails.Income(card, 5_000, food, shop),
)
private val refundFromMarket = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1715)), date = LocalDate(2026, 11, 9),
    details = OperationDetails.Income(card, 5_000, food, market),
)
private val salaryFromShop = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1716)), date = LocalDate(2026, 11, 14),
    details = OperationDetails.Income(card, 900_000, salary, shop),
)
private val salaryWithoutPayee = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1717)), date = LocalDate(2026, 11, 14),
    details = OperationDetails.Income(card, 100_000, salary, null),
)
private val savingsReturn = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1718)), date = LocalDate(2026, 11, 15),
    details = OperationDetails.Transfer(deposit, 700_000, card, 700_000, null),
)
private val savingsTransfer = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1719)), date = LocalDate(2026, 11, 16),
    details = OperationDetails.Transfer(card, 20_000, deposit, 20_000, null),
)
private val debtToFriend = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1720)), date = LocalDate(2026, 11, 10),
    details = OperationDetails.Debt(card, 20_000, DebtDirection.GIVEN, friend),
)
private val dollarAtShop = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1721)), date = LocalDate(2026, 11, 12),
    details = OperationDetails.Expense(usdCard, 1_000, food, shop),
)
private val octoberAtShopBeforeToday = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1722)), date = LocalDate(2026, 10, 10),
    details = OperationDetails.Expense(card, 10_000, food, shop),
)
private val octoberAtShopAfterToday = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1723)), date = LocalDate(2026, 10, 20),
    details = OperationDetails.Expense(card, 99_000, food, shop),
)
private val octoberAtMarket = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1724)), date = LocalDate(2026, 10, 10),
    details = OperationDetails.Expense(card, 10_000, food, market),
)
private val historyAnchor = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1725)), date = LocalDate(2026, 1, 10),
    details = OperationDetails.Expense(card, 1_000, taxi, null),
)

private val smallAtShop = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1726)), date = LocalDate(2026, 11, 4),
    details = OperationDetails.Expense(card, 1_000, food, shop),
)

private fun bookOf(vararg operations: Operation) = AnalyticsBook.build(baseInput.copy(operations = operations.toList()))

class PayeesReportTest {
    @Test
    fun `WHEN expenses of two payees reported EXPECT rows by amount with count and average ticket`() {
        // Prepare
        val expected = listOf(
            PayeeShare(market, Money(50_000, AMD), 1, Money(50_000, AMD), 50_000.0 / 90_000, null),
            PayeeShare(shop, Money(40_000, AMD), 2, Money(20_000, AMD), 40_000.0 / 90_000, null),
        )

        // Do
        val actual = bookOf(atShopFirst, atShopSecond, atMarket).payees(november).rows

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expenses have no payee EXPECT them in one row without payee placed last`() {
        // Prepare
        val expected = listOf(market, shop, null)

        // Do
        val actual = bookOf(withoutPayee, atShopFirst, atMarket).payees(november).rows.map { it.payeeId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a refund came from a payee EXPECT its amount net and only expenses counted`() {
        // Prepare
        val expected = Pair(Money(25_000, AMD), 1)

        // Do
        val row = bookOf(atShopFirst, refundFromShop).payees(november).rows.single()
        val actual = Pair(row.amount, row.operationCount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only a refund in the period EXPECT no average ticket`() {
        // Prepare
        val expected = null

        // Do
        val actual = bookOf(refundFromShop).payees(november).rows.single().averageTicket

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN refund exceeds expenses of a payee EXPECT no average ticket`() {
        // Prepare
        val expected = Triple(Money(-4_000, AMD), 1, null)

        // Do
        val row = bookOf(smallAtShop, refundFromShop).payees(november).rows.single()
        val actual = Triple(row.amount, row.operationCount, row.averageTicket)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN incomes reported EXPECT incomes by payee without money back from savings`() {
        // Prepare
        val expected = listOf(shop to Money(900_000, AMD))

        // Do
        val rows = bookOf(salaryFromShop, savingsReturn).payees(november, TopKind.INCOMES).rows
        val actual = rows.map { it.payeeId to it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expenses reported EXPECT incomes left out`() {
        // Prepare
        val expected = listOf(shop)

        // Do
        val actual = bookOf(atShopFirst, salaryFromShop, salaryWithoutPayee).payees(november).rows.map { it.payeeId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expenses reported EXPECT total equal to the categories total`() {
        // Prepare
        val book = bookOf(atShopFirst, withoutPayee, refundFromShop, savingsTransfer, debtToFriend)
        val expected = book.categories(november).total

        // Do
        val actual = book.payees(november).total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN savings transfer in the period EXPECT it in the row without payee`() {
        // Prepare
        val expected = PayeeShare(null, Money(20_000, AMD), 1, Money(20_000, AMD), 1.0, null)

        val fromEnvelope = savingsTransfer.copy(details = OperationDetails.Transfer(card, 20_000, deposit, 20_000, food))

        // Do
        val actual = bookOf(fromEnvelope).payees(november).rows.single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN previous period has the payee EXPECT delta up to the same day`() {
        // Prepare
        val expected = Delta(Money(10_000, AMD), Money(40_000, AMD), Money(30_000, AMD), 3.0, false)

        // Do
        val book = bookOf(historyAnchor, octoberAtShopBeforeToday, octoberAtShopAfterToday, atShopFirst, atShopSecond)
        val actual = book.payees(november).rows.single().delta

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee is absent in the previous period EXPECT delta new`() {
        // Prepare
        val expected = Delta(Money(0, AMD), Money(50_000, AMD), Money(50_000, AMD), null, true)

        // Do
        val rows = bookOf(historyAnchor, octoberAtShopBeforeToday, atMarket).payees(november).rows
        val actual = rows.single { it.payeeId == market }.delta

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN history does not reach the previous period EXPECT no base and no deltas`() {
        // Prepare
        val expected = Pair(false, listOf(null, null))

        // Do
        val report = bookOf(atShopFirst, atMarket).payees(november)
        val actual = Pair(report.baseAvailable, report.rows.map { it.delta })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is in another currency EXPECT amount in main currency by the rate of the day`() {
        // Prepare
        val expected = Money(410_000, AMD)

        // Do
        val actual = bookOf(dollarAtShop).payees(november).rows.single().amount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt given to a person EXPECT the person as a payee row`() {
        // Prepare
        val expected = listOf(friend)

        // Do
        val actual = bookOf(debtToFriend).payees(november).rows.map { it.payeeId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations with and without payee EXPECT counts of operations with payee and of all`() {
        // Prepare
        val expected = Pair(2, 3)

        // Do
        val report = bookOf(atShopFirst, atShopSecond, withoutPayee).payees(november)
        val actual = Pair(report.operationsWithPayee, report.operationCount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN flows of a payee requested EXPECT only its operations newest first with signed total`() {
        // Prepare
        val expected = Pair(listOf(refundFromShop.id, atShopSecond.id, atShopFirst.id), Money(35_000, AMD))

        // Do
        val selection = bookOf(atShopFirst, atShopSecond, refundFromShop, atMarket, refundFromMarket)
            .payeeFlows(november, TopKind.EXPENSES, shop)
        val actual = Pair(selection.flows.map { it.operationId }, selection.total)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN flows without payee requested EXPECT operations that have no payee`() {
        // Prepare
        val expected = listOf(withoutPayee.id)

        // Do
        val actual = bookOf(atShopFirst, withoutPayee).payeeFlows(november, TopKind.EXPENSES, null).flows.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income flows without payee requested EXPECT money back from savings left out`() {
        // Prepare
        val expected = listOf(salaryWithoutPayee.id)

        // Do
        val selection = bookOf(salaryWithoutPayee, savingsReturn, salaryFromShop).payeeFlows(november, TopKind.INCOMES, null)
        val actual = selection.flows.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }
}
