package app.moneta.feature.budget.state

import app.moneta.core.budget.BudgetCalculator
import app.moneta.core.budget.BudgetInput
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.Figure
import app.moneta.core.budget.RateTable
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.budget.BudgetAllocation
import app.moneta.core.model.budget.BudgetAllocationId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val september = YearMonth(2026, 9)
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val meta = RecordMeta(Instant.DISTANT_PAST, Instant.DISTANT_PAST, null, AuthorId(Uuid.NIL))

private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000081"))
private val home = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000082"))
private val rent = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000083"))
private val utilities = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000084"))
private val old = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000085"))
private val gone = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000086"))
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))

private val categories = listOf(
    Category(CategoryId.UNCATEGORIZED, null, "Uncategorized", CategoryKind.EXPENSE, false, true, null, null, null, meta),
    Category(food, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(home, null, "Home", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(rent, home, "Rent", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(utilities, home, "Utilities", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(old, null, "Old", CategoryKind.EXPENSE, true, false, null, null, null, meta),
    Category(gone, null, "Gone", CategoryKind.EXPENSE, true, false, null, null, null, meta),
)

private val foodExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000201")), LocalDate(2026, 12, 2),
    OperationDetails.Expense(card, 2_000, food, null), null, emptySet(), null, null, null, meta,
)
private val foodNovemberExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000202")), LocalDate(2026, 11, 2),
    OperationDetails.Expense(card, 6_000, food, null), null, emptySet(), null, null, null, meta,
)
private val rentExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000203")), LocalDate(2026, 12, 3),
    OperationDetails.Expense(card, 25_000, rent, null), null, emptySet(), null, null, null, meta,
)
private val utilitiesExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000204")), LocalDate(2026, 12, 4),
    OperationDetails.Expense(card, 5_000, utilities, null), null, emptySet(), null, null, null, meta,
)
private val utilitiesRefund = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000205")), LocalDate(2026, 12, 5),
    OperationDetails.Income(card, 1_000, utilities, null), null, emptySet(), null, null, null, meta,
)
private val uncategorizedExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000206")), LocalDate(2026, 12, 6),
    OperationDetails.Expense(card, 700, CategoryId.UNCATEGORIZED, null), null, emptySet(), null, null, null, meta,
)

private val foodNovember = BudgetAllocation(BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000301")), food, november, Money(9_000, AMD), null, meta)
private val foodDecember = BudgetAllocation(BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000302")), food, december, Money(8_000, AMD), null, meta)
private val homeDecember = BudgetAllocation(BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000303")), home, december, Money(2_000, AMD), null, meta)
private val rentDecember = BudgetAllocation(BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000304")), rent, december, Money(30_000, AMD), null, meta)
private val utilitiesDecember = BudgetAllocation(BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000305")), utilities, december, Money(3_000, AMD), null, meta)
private val oldDecember = BudgetAllocation(BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000306")), old, december, Money(1_000, AMD), null, meta)

private val input = BudgetInput(
    mainCurrency = AMD,
    startMonth = october,
    accounts = listOf(
        Account(card, "Card", AccountType.CARD, AMD, true, false, Money(100_000, AMD), LocalDate(2026, 1, 1), null, null, meta),
    ),
    categories = categories,
    operations = listOf(foodExpense, foodNovemberExpense, rentExpense, utilitiesExpense, utilitiesRefund, uncategorizedExpense),
    allocations = listOf(foodNovember, foodDecember, homeDecember, rentDecember, utilitiesDecember, oldDecember),
    rates = RateTable(emptyList(), AMD),
    today = LocalDate(2026, 12, 10),
)
private val ledger = BudgetCalculator.calculate(input, december)
private val zero = Figure(Money(0, AMD), emptyList())
private val calculated = ledger.month(december) as BudgetMonth.Active
private val shown = BudgetSnapshot.Ready(
    calculated.copy(envelopes = calculated.envelopes + Envelope(gone, zero, zero, zero, zero, zero)),
    previous = listOf(ledger.month(september), ledger.month(october), ledger.month(november)),
)
private val state = BudgetUiMapper.budget(shown, categories, emptyList()) as BudgetUiState.Ready

/** «Old» spent exactly what was allocated to it: archived, with a month but no money. */
private val oldSpentOut = BudgetUiMapper.budget(
    BudgetSnapshot.Ready(
        BudgetCalculator.calculate(
            input.copy(
                operations = input.operations + Operation(
                    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000207")), LocalDate(2026, 12, 7),
                    OperationDetails.Expense(card, 1_000, old, null), null, emptySet(), null, null, null, meta,
                ),
            ),
            december,
        ).month(december),
    ),
    categories,
    emptyList(),
) as BudgetUiState.Ready

/** As [withoutOwnMoney], the parent archived: its own envelope is in the month with no line in any figure. */
private val archivedParent = BudgetUiMapper.budget(
    BudgetSnapshot.Ready(
        (BudgetCalculator.calculate(input.copy(operations = emptyList(), allocations = listOf(rentDecember)), december)
            .month(december) as BudgetMonth.Active).let { month ->
            month.copy(envelopes = month.envelopes.filterNot { it.categoryId == home } + Envelope(home, zero, zero, zero, zero, zero))
        },
    ),
    categories.map { if (it.id == home) it.copy(archived = true) else it },
    emptyList(),
) as BudgetUiState.Ready

/**
 * Figures only in November: «Gone», archived since; «Utilities», the own money of the group and «Без категории» —
 * with no line at all in December.
 */
private val pastOnly = input.copy(
    operations = listOf(
        foodNovemberExpense,
        foodNovemberExpense.copy(
            id = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000208")),
            details = OperationDetails.Expense(card, 1_000, gone, null),
        ),
        foodNovemberExpense.copy(
            id = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000209")),
            details = OperationDetails.Expense(card, 2_000, CategoryId.UNCATEGORIZED, null),
        ),
        foodNovemberExpense.copy(
            id = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000210")),
            details = OperationDetails.Expense(card, 3_000, utilities, null),
        ),
        foodNovemberExpense.copy(
            id = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000211")),
            details = OperationDetails.Expense(card, 4_000, home, null),
        ),
    ),
    allocations = listOf(rentDecember),
)
private val withPastOnly = BudgetCalculator.calculate(pastOnly, december).let { calculated ->
    BudgetUiMapper.budget(
        BudgetSnapshot.Ready(
            calculated.month(december),
            previous = listOf(calculated.month(september), calculated.month(october), calculated.month(november)),
        ),
        categories,
        emptyList(),
    ) as BudgetUiState.Ready
}

/** The same tree with nothing on the group's own envelope. */
private val withoutOwnMoney = BudgetUiMapper.budget(
    BudgetSnapshot.Ready(
        BudgetCalculator.calculate(
            input.copy(operations = emptyList(), allocations = listOf(rentDecember)), december,
        ).month(december),
    ),
    categories,
    emptyList(),
) as BudgetUiState.Ready

private val allRows = listOf(
    BudgetRowKey.Total,
    BudgetRowKey.Envelope(food),
    BudgetRowKey.Group(home),
    BudgetRowKey.Envelope(home),
    BudgetRowKey.Envelope(rent),
    BudgetRowKey.Envelope(utilities),
    BudgetRowKey.Envelope(old),
    BudgetRowKey.Uncategorized,
)

class BudgetTableRowsTest {

    @Test
    fun `WHEN rows built EXPECT total, then groups by name with own money first and uncategorized last`() {
        // Prepare
        val expected = allRows

        // Do
        val actual = budgetRows(state, emptySet(), december, null).map { it.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rows built EXPECT every key different, as a string too`() {
        // Prepare
        val expected = allRows.size

        // Do
        val actual = budgetRows(state, emptySet(), december, null).map { it.key.toString() }.toSet().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rows built EXPECT only envelope rows editable`() {
        // Prepare
        val expected = allRows.filterIsInstance<BudgetRowKey.Envelope>()

        // Do
        val actual = budgetRows(state, emptySet(), december, null).filter { it.editable }.map { it.key }

        // Check
        assertEquals<List<BudgetRowKey>>(expected, actual)
    }

    @Test
    fun `WHEN group folded EXPECT only its row, marked folded`() {
        // Prepare
        val expected = listOf<Pair<BudgetRowKey, Boolean?>>(
            BudgetRowKey.Total to null,
            BudgetRowKey.Envelope(food) to null,
            BudgetRowKey.Group(home) to true,
            BudgetRowKey.Envelope(old) to null,
            BudgetRowKey.Uncategorized to null,
        )

        // Do
        val actual = budgetRows(state, setOf(home.value.toString()), december, null).map { it.key to it.collapsed }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group has no own money EXPECT its own row only while a row of the group is current`() {
        // Prepare
        val currents = listOf(
            null, BudgetRowKey.Envelope(food), BudgetRowKey.Envelope(rent), BudgetRowKey.Group(home), BudgetRowKey.Envelope(home),
        )
        val expected = listOf(false, false, true, true, true)

        // Do
        val actual = currents.map { current ->
            budgetRows(withoutOwnMoney, emptySet(), december, current).any { it.key == BudgetRowKey.Envelope(home) }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN uncategorized holds money of its own EXPECT an ordinary editable row`() {
        // Prepare
        val allocation = BudgetAllocation(
            BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000307")), CategoryId.UNCATEGORIZED, december, Money(500, AMD), null, meta,
        )
        val month = BudgetCalculator.calculate(input.copy(allocations = input.allocations + allocation), december).month(december)
        val listed = BudgetUiMapper.budget(BudgetSnapshot.Ready(month), categories, emptyList()) as BudgetUiState.Ready
        val expected = listOf<Pair<BudgetRowKey, Boolean>>(BudgetRowKey.Envelope(CategoryId.UNCATEGORIZED) to true)

        // Do
        val actual = budgetRows(listed, emptySet(), december, null)
            .filter { it.name == "Без категории" }.map { it.key to it.editable }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is before the budget start EXPECT no editable rows and no carryover or available`() {
        // Prepare
        val before = BudgetUiMapper.budget(
            BudgetSnapshot.Ready(ledger.month(september)), categories, emptyList(),
        ) as BudgetUiState.Ready
        val expected = emptyList<BudgetRow>()

        // Do
        val rows = budgetRows(before, emptySet(), december, null)
        val actual = rows.filter { it.editable || it.carryover != null || it.available != null }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rows built EXPECT carryover plus allocation less spending plus coverage equal to available in each`() {
        // Prepare
        val members = mapOf<BudgetRowKey, List<EnvelopeUi>>(
            BudgetRowKey.Total to state.envelopes,
            BudgetRowKey.Group(home) to state.envelopes.filter { it.categoryId == home || it.parentId == home },
        )
        val rows = budgetRows(state, emptySet(), december, null)
        val expected = rows.map { it.available }

        // Do
        val actual = rows.map { row ->
            val of = members[row.key]
                ?: state.envelopes.filter { it.categoryId == ((row.key as? BudgetRowKey.Envelope)?.id ?: CategoryId.UNCATEGORIZED) }
            row.carryover!! + row.allocated - row.spent + of.map { it.covered!!.total }.sum(AMD)
        }

        // Check
        assertEquals<List<Money?>>(expected, actual)
    }

    @Test
    fun `WHEN rows built EXPECT the top rows adding up to the total`() {
        // Prepare
        val rows = budgetRows(state, emptySet(), december, null)
        val total = rows.first()
        val top = rows.drop(1).filterNot { it.child }
        val expected = listOf(total.carryover, total.allocated, total.spent, total.expense, total.refunds, total.available)

        // Do
        val actual = listOf(
            top.map { it.carryover!! }.sum(AMD), top.map { it.allocated }.sum(AMD), top.map { it.spent }.sum(AMD),
            top.map { it.expense }.sum(AMD), top.map { it.refunds }.sum(AMD), top.map { it.available!! }.sum(AMD),
        )

        // Check
        assertEquals<List<Money?>>(expected, actual)
    }

    @Test
    fun `WHEN there were refunds EXPECT spending net of them with both parts in row, group and total`() {
        // Prepare
        val expected = listOf(
            Triple(Money(4_000, AMD), Money(5_000, AMD), Money(1_000, AMD)),
            Triple(Money(29_000, AMD), Money(30_000, AMD), Money(1_000, AMD)),
            Triple(Money(31_700, AMD), Money(32_700, AMD), Money(1_000, AMD)),
        )

        // Do
        val rows = budgetRows(state, emptySet(), december, null)
        val actual = listOf(BudgetRowKey.Envelope(utilities), BudgetRowKey.Group(home), BudgetRowKey.Total)
            .map { key -> rows.first { it.key == key }.let { Triple(it.spent, it.expense, it.refunds) } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN past months had spending EXPECT them next to the row and their average as usual`() {
        // Prepare
        val expected = Money(6_000, AMD) to listOf(null, null, Money(6_000, AMD))

        // Do
        val row = budgetRows(state, emptySet(), december, null).first { it.key == BudgetRowKey.Envelope(food) }
        val actual = row.usual to row.past.map { it?.spent?.takeIf { spent -> !spent.isZero } }

        // Check
        assertEquals<Pair<Money?, List<Money?>>>(expected, actual)
    }

    @Test
    fun `WHEN parent archived with no money of its own EXPECT no own row even while the group is current`() {
        // Prepare
        val expected = listOf(BudgetRowKey.Total, BudgetRowKey.Group(home), BudgetRowKey.Envelope(rent))

        // Do
        val actual = budgetRows(archivedParent, emptySet(), december, BudgetRowKey.Group(home)).map { it.key }
            .filter { it != BudgetRowKey.Envelope(food) && it != BudgetRowKey.Envelope(utilities) }

        // Check
        assertEquals<List<BudgetRowKey>>(expected, actual)
    }

    @Test
    fun `WHEN archived envelope holds no money EXPECT its row shown and closed to edits`() {
        // Prepare
        val expected = listOf<Pair<BudgetRowKey, Boolean>>(BudgetRowKey.Envelope(old) to false)

        // Do
        val actual = budgetRows(oldSpentOut, emptySet(), december, null)
            .filter { it.key == BudgetRowKey.Envelope(old) }.map { it.key to it.editable }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope is below zero EXPECT no mark of a shortage and the hint kept`() {
        // Prepare
        val expected = null to "перерасход"

        // Do
        val row = budgetRows(state, emptySet(), december, null).first { it.key == BudgetRowKey.Uncategorized }
        val actual = row.mark to row.note

        // Check
        assertEquals<Pair<RowMark?, String?>>(expected, actual)
    }

    @Test
    fun `WHEN past months shown EXPECT the top rows adding up to the total in each of them`() {
        // Prepare
        val rows = budgetRows(withPastOnly, emptySet(), december, null, showsPast = true)
        val top = rows.drop(1).filterNot { it.child }
        val expected = rows.first().past.map { Triple(it!!.allocated, it.spent, it.available ?: Money(0, AMD)) }

        // Do
        val actual = (0..2).map { i ->
            val figures = top.mapNotNull { it.past[i] }
            Triple(
                figures.map { it.allocated }.sum(AMD), figures.map { it.spent }.sum(AMD),
                figures.mapNotNull { it.available }.sum(AMD),
            )
        }

        // Check
        assertEquals<List<Triple<Money, Money, Money>>>(expected, actual)
    }

    @Test
    fun `WHEN a row has figures only in past months EXPECT it listed with them and closed to edits`() {
        // Prepare
        val keys = listOf(
            BudgetRowKey.Envelope(gone), BudgetRowKey.Envelope(utilities), BudgetRowKey.Envelope(home), BudgetRowKey.Uncategorized,
        )
        // «Utilities» is a live envelope of December: listed and editable either way.
        val expected = listOf(
            listOf(null, true, null, null),
            listOf(false, true, false, false),
        )

        // Do
        val actual = listOf(false, true).map { shows ->
            val rows = budgetRows(withPastOnly, emptySet(), december, null, showsPast = shows)
            keys.map { key -> rows.firstOrNull { it.key == key }?.editable }
        }

        // Check
        assertEquals<List<List<Boolean?>>>(expected, actual)
    }
}
