package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AMD
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.baseInput
import app.moneytracker.core.analytics.card
import app.moneytracker.core.analytics.food
import app.moneytracker.core.analytics.meta
import app.moneytracker.core.analytics.operationTemplate
import app.moneytracker.core.analytics.taxi
import app.moneytracker.core.model.budget.BudgetAllocation
import app.moneytracker.core.model.budget.BudgetAllocationId
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.uuid.Uuid

private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))
private val august = YearMonth(2026, 8)
private val september = YearMonth(2026, 9)
private val october = YearMonth(2026, 10)
private val novemberMonth = YearMonth(2026, 11)

private val taxiAugustAllocation = BudgetAllocation(
    BudgetAllocationId(Uuid.fromLongs(0, 1401)), taxi, august, Money(500_000, AMD), null, meta,
)
private val taxiSeptemberAllocation = taxiAugustAllocation.copy(id = BudgetAllocationId(Uuid.fromLongs(0, 1402)), month = september)
private val taxiOctoberAllocation = taxiAugustAllocation.copy(id = BudgetAllocationId(Uuid.fromLongs(0, 1403)), month = october)
private val taxiNovemberAllocation = taxiAugustAllocation.copy(id = BudgetAllocationId(Uuid.fromLongs(0, 1404)), month = novemberMonth)
private val foodAugustAllocation = taxiAugustAllocation.copy(
    id = BudgetAllocationId(Uuid.fromLongs(0, 1405)), categoryId = food, month = august, amount = Money(1_000_000, AMD),
)
private val foodSeptemberAllocation = foodAugustAllocation.copy(id = BudgetAllocationId(Uuid.fromLongs(0, 1406)), month = september)
private val foodOctoberAllocation = foodAugustAllocation.copy(id = BudgetAllocationId(Uuid.fromLongs(0, 1407)), month = october)
private val foodNovemberAllocation = foodAugustAllocation.copy(id = BudgetAllocationId(Uuid.fromLongs(0, 1408)), month = novemberMonth)

private val taxiAugust = operationTemplate.copy(
    id = OperationId(Uuid.fromLongs(0, 1411)), date = LocalDate(2026, 8, 5), details = OperationDetails.Expense(card, 600_000, taxi, null),
)
private val taxiSeptember = taxiAugust.copy(
    id = OperationId(Uuid.fromLongs(0, 1412)), date = LocalDate(2026, 9, 5), details = OperationDetails.Expense(card, 700_000, taxi, null),
)
private val taxiOctober = taxiAugust.copy(
    id = OperationId(Uuid.fromLongs(0, 1413)), date = LocalDate(2026, 10, 5), details = OperationDetails.Expense(card, 800_000, taxi, null),
)
private val taxiNovember = taxiAugust.copy(
    id = OperationId(Uuid.fromLongs(0, 1414)), date = LocalDate(2026, 11, 5), details = OperationDetails.Expense(card, 200_000, taxi, null),
)
private val foodAugust = taxiAugust.copy(
    id = OperationId(Uuid.fromLongs(0, 1415)), details = OperationDetails.Expense(card, 1_200_000, food, null),
)
private val foodSeptember = taxiSeptember.copy(
    id = OperationId(Uuid.fromLongs(0, 1416)), details = OperationDetails.Expense(card, 1_200_000, food, null),
)
private val foodOctober = taxiOctober.copy(
    id = OperationId(Uuid.fromLongs(0, 1417)), details = OperationDetails.Expense(card, 500_000, food, null),
)
private val foodNovember = taxiNovember.copy(
    id = OperationId(Uuid.fromLongs(0, 1418)), details = OperationDetails.Expense(card, 500_000, food, null),
)

private val allocations = listOf(
    taxiAugustAllocation, taxiSeptemberAllocation, taxiOctoberAllocation, taxiNovemberAllocation,
    foodAugustAllocation, foodSeptemberAllocation, foodOctoberAllocation, foodNovemberAllocation,
)
private val spending = listOf(
    taxiAugust, taxiSeptember, taxiOctober, taxiNovember, foodAugust, foodSeptember, foodOctober, foodNovember,
)
private val startedInAugust = AnalyticsBook.build(
    baseInput.copy(budgetStartMonth = august, allocations = allocations, operations = spending),
)

private fun readyEnvelope(book: AnalyticsBook, id: CategoryId): EnvelopePlanFact {
    val report = book.planFact(november)
    assertIs<PlanFactReport.Ready>(report)
    return report.envelopes.first { it.categoryId == id }
}

class PlanFactReportTest {
    @Test
    fun `WHEN envelope spent over allocation in three of four months EXPECT stable overspending`() {
        // Prepare
        val expected = Pair(3, true)

        // Do
        val envelope = readyEnvelope(startedInAugust, taxi)
        val actual = Pair(envelope.overspentMonths, envelope.isStableOverspending)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope spent over allocation in two of four months EXPECT no stable overspending`() {
        // Prepare
        val expected = Pair(2, false)

        // Do
        val envelope = readyEnvelope(startedInAugust, food)
        val actual = Pair(envelope.overspentMonths, envelope.isStableOverspending)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plan fact reported EXPECT spent ratio and amounts of the cell`() {
        // Prepare
        val expected = PlanFactCell(august, Money(500_000, AMD), Money(600_000, AMD), 1.2, isPartial = false)

        // Do
        val actual = readyEnvelope(startedInAugust, taxi).cells.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is before budget start EXPECT its cell from the reference envelopes`() {
        // Prepare
        val expected = Pair(Money(500_000, AMD), Money(600_000, AMD))

        // Do
        val book = AnalyticsBook.build(
            baseInput.copy(budgetStartMonth = october, allocations = allocations, operations = spending),
        )
        val cell = readyEnvelope(book, taxi).cells.first()
        val actual = Pair(cell.allocated, cell.spent)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget has no start month EXPECT budget not started`() {
        // Prepare
        val expected = PlanFactReport.BudgetNotStarted

        // Do
        val actual = AnalyticsBook.build(baseInput.copy(budgetStartMonth = null)).planFact(november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plan fact reported EXPECT spent equal to net expense of the book by envelope`() {
        // Prepare
        val expected = listOf(600_000L, 700_000L, 800_000L, 200_000L)

        // Do
        val actual = readyEnvelope(startedInAugust, taxi).cells.map { it.spent.amountMinor }
        val bookNet = startedInAugust.byMonth.toList().sortedBy { it.first }.map { it.second.expenseByCategory.getValue(taxi) }
        assertEquals(bookNet, actual)

        // Check
        assertEquals(expected, actual)
    }
}
