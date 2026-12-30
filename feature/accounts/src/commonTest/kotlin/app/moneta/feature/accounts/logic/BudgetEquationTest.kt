package app.moneta.feature.accounts.logic

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.Figure
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.AMD
import app.moneta.feature.accounts.USD
import app.moneta.feature.accounts.list.equationUi
import app.moneta.feature.accounts.list.EquationUi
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
    envelopes = listOf(envelope(5, 800_000), envelope(6, -20_000)),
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
    fun `WHEN money is allocated to January EXPECT it told apart from the envelopes of the month`() {
        // Prepare
        val expected = Money(20_000, AMD)

        // Do
        val actual = BudgetEquationBuilder.compute(month, Money(933_558, AMD))!!.later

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

    private fun summaryOf(uncategorized: Long, accounts: Long): AccountsSummary {
        val withUncategorized = month.copy(envelopes = month.envelopes + envelope(3, uncategorized).copy(categoryId = CategoryId.UNCATEGORIZED))
        return AccountsSummary(
            total = Money(accounts, AMD),
            inBudget = AccountGroup(Money(accounts, AMD), emptyList()),
            offBudget = AccountGroup(Money(0, AMD), emptyList()),
            hidden = emptyList(),
            missingRates = emptySet(),
            ratesCaption = null,
            budget = BudgetEquationBuilder.compute(withUncategorized, Money(accounts, AMD)),
        )
    }

    /** The right side of the bar added up as it reads. */
    private fun added(ui: EquationUi): Long =
        ui.terms.sumOf { if (it.sign == "−") -it.value.amountMinor else it.value.amountMinor }

    @Test
    fun `WHEN money is spent without a category EXPECT it out of envelopes and subtracted the sides equal`() {
        // Prepare: 7 800 in envelopes without it, 2 000 free of the 1 535,58 and the January money inside envelopes
        val summary = summaryOf(uncategorized = -30_000, accounts = 903_558)
        val expected = listOf<Any>(listOf("=" to 800_000L, "+" to 133_558L, "−" to 30_000L), 903_558L, 903_558L)

        // Do
        val ui = equationUi(summary)
        val actual = listOf<Any>(ui.terms.map { it.sign to it.value.amountMinor }, added(ui), ui.total.amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN returns leave money without a category EXPECT it added the sides equal`() {
        // Prepare
        val summary = summaryOf(uncategorized = 30_000, accounts = 963_558)
        val expected = listOf<Any>(listOf("=" to 800_000L, "+" to 133_558L, "+" to 30_000L), 963_558L, 963_558L)

        // Do
        val ui = equationUi(summary)
        val actual = listOf<Any>(ui.terms.map { it.sign to it.value.amountMinor }, added(ui), ui.total.amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the budget holds more than the listed accounts EXPECT the whole sum marked`() {
        // Prepare: a hidden budget account keeps 500 of the money
        val summary = summaryOf(uncategorized = 0, accounts = 933_558).let {
            it.copy(inBudget = AccountGroup(Money(883_558, AMD), emptyList()))
        }
        val expected = Money(933_558, AMD) to true

        // Do
        val ui = equationUi(summary)
        val actual = ui.total to ui.withHidden

        // Check
        assertEquals(expected, actual)
    }
}
