package app.moneta.feature.accounts.logic

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.Figure
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.AMD
import app.moneta.feature.accounts.USD
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.uuid.Uuid

private val december = YearMonth(2026, 12)
private val january = YearMonth(2027, 1)

private fun category(n: Long) = CategoryId(Uuid.fromLongs(0, n))

private fun figure(minor: Long) = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(category(99), december, Money(minor, AMD))))

private fun envelope(n: Long, availableMinor: Long) = Envelope(
    categoryId = category(n),
    carryover = figure(0),
    allocated = figure(availableMinor),
    activity = figure(0),
    available = figure(availableMinor),
    expected = figure(0),
)

/** «Свободно» of 1 335,58 ֏ with 200 ֏ already allocated to January: the shown free is what is left after it. */
private val freeWithJanuary = Figure.of(
    AMD,
    listOf(
        BreakdownLine.AllocationLine(category(98), december, Money(153_558, AMD)),
        BreakdownLine.FutureAllocationsLine(january, Money(-20_000, AMD)),
    ),
)

private val month = BudgetMonth.Active(
    month = december,
    mainCurrency = AMD,
    startMonth = december,
    free = freeWithJanuary,
    envelopes = listOf(envelope(1, 800_000), envelope(2, -20_000)),
    warnings = emptyList(),
)

class BudgetEquationTest {

    @Test
    fun `WHEN month has envelopes and later allocations EXPECT both counted in envelopes`() {
        // Prepare
        val expected = Money(800_000, AMD)

        // Do
        val actual = BudgetEquationBuilder.compute(month, Money(933_558, AMD))!!.inEnvelopes

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget accounts equal envelopes plus free EXPECT no gap`() {
        // Prepare
        val budgetAccounts = Money(933_558, AMD)

        // Do
        val actual = BudgetEquationBuilder.compute(month, budgetAccounts)!!.gap

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN budget accounts differ by less than a whole unit EXPECT no gap`() {
        // Prepare
        val budgetAccounts = Money(933_657, AMD)

        // Do
        val actual = BudgetEquationBuilder.compute(month, budgetAccounts)!!.gap

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN budget accounts are more than envelopes plus free EXPECT positive gap`() {
        // Prepare
        val expected = Money(215_000, AMD)

        // Do
        val actual = BudgetEquationBuilder.compute(month, Money(1_148_558, AMD))!!.gap

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget accounts are less than envelopes plus free EXPECT negative gap`() {
        // Prepare
        val expected = Money(-100, AMD)

        // Do
        val actual = BudgetEquationBuilder.compute(month, Money(933_458, AMD))!!.gap

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN totals are in another currency than the budget EXPECT no equation`() {
        // Prepare
        val budgetAccounts = Money(933_558, USD)

        // Do
        val actual = BudgetEquationBuilder.compute(month, budgetAccounts)

        // Check
        assertNull(actual)
    }
}
