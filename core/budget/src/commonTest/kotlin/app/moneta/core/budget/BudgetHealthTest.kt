package app.moneta.core.budget

import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000f1"))
private val taxi = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000f2"))
private val rent = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000f3"))

private val zero = Figure.of(AMD, emptyList())
private val free5000 = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(food, december, Money(5_000, AMD))))
private val freeMinus1 = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(food, december, Money(-1, AMD))))
private val available3000 = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(food, december, Money(3_000, AMD))))
private val availableMinus500 = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(rent, december, Money(-500, AMD))))
private val availableMinus2000 = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(taxi, december, Money(-2_000, AMD))))
private val availableMinus5000 = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(food, december, Money(-5_000, AMD))))
private val availableMinus5001 = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(food, december, Money(-5_001, AMD))))

private val envelopeZero = Envelope(food, zero, zero, zero, zero, zero)
private val envelopeWith3000 = Envelope(food, zero, zero, zero, available3000, zero)
private val envelopeMinus500 = Envelope(rent, zero, zero, zero, availableMinus500, zero)
private val envelopeMinus2000 = Envelope(taxi, zero, zero, zero, availableMinus2000, zero)
private val envelopeMinus5000 = Envelope(food, zero, zero, zero, availableMinus5000, zero)
private val uncategorizedMinus2000 = Envelope(CategoryId.UNCATEGORIZED, zero, zero, zero, availableMinus2000, zero)
private val envelopeMinus5001 = Envelope(food, zero, zero, zero, availableMinus5001, zero)

class BudgetHealthTest {
    @Test
    fun `WHEN overspend equals free money EXPECT overspent because the envelope still waits to be covered`() {
        // Prepare
        val snapshot = BudgetSnapshot.Ready(BudgetMonth.Active(december, AMD, october, free5000, listOf(envelopeMinus5000), emptyList()))
        val expected = BudgetHealth.Status.Overspent

        // Do
        val actual = (snapshot.toHealth() as BudgetHealth.Tracked).status

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN overspend exceeds free money by one minor unit EXPECT short`() {
        // Prepare
        val snapshot = BudgetSnapshot.Ready(BudgetMonth.Active(december, AMD, october, free5000, listOf(envelopeMinus5001), emptyList()))
        val expected = BudgetHealth.Status.Short

        // Do
        val actual = (snapshot.toHealth() as BudgetHealth.Tracked).status

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money negative without overspend EXPECT short`() {
        // Prepare
        val snapshot = BudgetSnapshot.Ready(BudgetMonth.Active(december, AMD, october, freeMinus1, listOf(envelopeZero), emptyList()))
        val expected = BudgetHealth.Status.Short

        // Do
        val actual = (snapshot.toHealth() as BudgetHealth.Tracked).status

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money zero without overspend EXPECT ok`() {
        // Prepare
        val snapshot = BudgetSnapshot.Ready(
            BudgetMonth.Active(december, AMD, october, zero, listOf(envelopeZero, envelopeWith3000), emptyList()),
        )
        val expected = BudgetHealth.Status.Ok

        // Do
        val actual = (snapshot.toHealth() as BudgetHealth.Tracked).status

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN some envelopes have money and others are overspent EXPECT overspend sums only negative available`() {
        // Prepare
        val snapshot = BudgetSnapshot.Ready(
            BudgetMonth.Active(
                december, AMD, october, free5000,
                listOf(envelopeWith3000, envelopeMinus2000, envelopeMinus500), emptyList(),
            ),
        )
        val expected = BudgetHealth.Tracked(december, Money(5_000, AMD), Money(2_500, AMD))

        // Do
        val actual = snapshot.toHealth()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only uncategorized is in minus within free money EXPECT ok because it is fixed by categorizing`() {
        // Prepare
        val snapshot = BudgetSnapshot.Ready(BudgetMonth.Active(december, AMD, october, free5000, listOf(uncategorizedMinus2000), emptyList()))
        val expected = BudgetHealth.Status.Ok

        // Do
        val actual = (snapshot.toHealth() as BudgetHealth.Tracked).status

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN uncategorized minus exceeds free money EXPECT ok because the budget shows it only as operations to sort out`() {
        // Prepare
        val snapshot = BudgetSnapshot.Ready(BudgetMonth.Active(december, AMD, october, zero, listOf(uncategorizedMinus2000), emptyList()))
        val expected = BudgetHealth.Status.Ok

        // Do
        val actual = (snapshot.toHealth() as BudgetHealth.Tracked).status

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelopes and uncategorized are in minus EXPECT overspent lists only the envelopes`() {
        // Prepare
        val month = BudgetMonth.Active(december, AMD, october, free5000, listOf(envelopeWith3000, uncategorizedMinus2000, envelopeMinus500), emptyList())
        val expected = listOf(envelopeMinus500)

        // Do
        val actual = month.overspent()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is before the budget start EXPECT not started`() {
        // Prepare
        val snapshot = BudgetSnapshot.Ready(BudgetMonth.BeforeStart(october, AMD, november, emptyList(), emptyList()))
        val expected = BudgetHealth.NotStarted

        // Do
        val actual = snapshot.toHealth()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget is not configured EXPECT not started`() {
        // Prepare
        val snapshot = BudgetSnapshot.NotConfigured(missingMainCurrency = true, missingStartMonth = true)
        val expected = BudgetHealth.NotStarted

        // Do
        val actual = snapshot.toHealth()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a subcategory is covered by its parent and the parent's own money is in minus EXPECT overspent lists only the parent`() {
        // Prepare
        val parentMinus = Envelope(
            food, zero, zero, zero, availableMinus500, zero,
            covered = Figure.of(AMD, listOf(BreakdownLine.CoveredChildLine(food, taxi, december, Money(-2_000, AMD)))),
        )
        val coveredChild = Envelope(
            taxi, zero, zero, availableMinus2000, zero, zero,
            covered = Figure.of(AMD, listOf(BreakdownLine.CoveredFromGroupLine(taxi, food, december, Money(2_000, AMD)))),
        )
        val month = BudgetMonth.Active(december, AMD, october, free5000, listOf(parentMinus, coveredChild), emptyList())
        val expected = listOf(food)

        // Do
        val actual = month.overspent().map { it.categoryId }

        // Check
        assertEquals(expected, actual)
    }
}
