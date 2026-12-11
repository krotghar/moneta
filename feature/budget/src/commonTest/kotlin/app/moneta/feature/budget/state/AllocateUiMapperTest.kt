package app.moneta.feature.budget.state

import app.moneta.core.designsystem.component.TreeLine
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.mapping.categoryColorOf
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.Figure
import app.moneta.core.budget.ReferenceEnvelope
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val september = YearMonth(2026, 9)
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)

private val home = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000031"))
private val rent = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000032"))
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000033"))
private val gym = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000034"))
private val uncategorized = CategoryId.UNCATEGORIZED
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))

private val categoryList = listOf(
    Category(uncategorized, null, "Uncategorized", CategoryKind.EXPENSE, false, true, null, null, null, meta),
    Category(home, null, "Home", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(rent, home, "Rent", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(food, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta),
)

private val categoriesWithArchived = categoryList + Category(gym, null, "Gym", CategoryKind.EXPENSE, true, false, null, null, null, meta)

private val zero = Figure(Money(0, AMD), emptyList())
private val rentAllocated = Figure(Money(3_000_000, AMD), emptyList())
private val foodAllocated = Figure(Money(1_000_000, AMD), emptyList())
private val foodOverspent = Figure(Money(-630_000, AMD), emptyList())
private val free = Figure(Money(7_000_000, AMD), emptyList())

private val spendingLine = BreakdownLine.OperationLine(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000101")), LocalDate(2026, 10, 8), OperationKind.EXPENSE, card, food,
    Money(1_420_040, AMD), null, Money(-1_420_040, AMD),
)
private val refundLine = BreakdownLine.OperationLine(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000102")), LocalDate(2026, 10, 9), OperationKind.INCOME, card, food,
    Money(20_000, AMD), null, Money(20_000, AMD),
)
private val foodActivity = Figure(Money(-1_400_040, AMD), listOf(spendingLine, refundLine))

private val activeNovember = BudgetMonth.Active(
    month = november,
    mainCurrency = AMD,
    startMonth = october,
    free = free,
    envelopes = listOf(
        Envelope(uncategorized, zero, zero, zero, zero, zero),
        Envelope(home, zero, zero, zero, zero, zero),
        Envelope(rent, zero, rentAllocated, zero, rentAllocated, zero),
        Envelope(food, zero, foodAllocated, zero, foodOverspent, zero),
    ),
    warnings = emptyList(),
)
private val activeOctober = BudgetMonth.Active(
    month = october,
    mainCurrency = AMD,
    startMonth = october,
    free = zero,
    envelopes = listOf(
        Envelope(rent, zero, zero, zero, zero, zero),
        Envelope(food, zero, zero, foodActivity, zero, zero),
    ),
    warnings = emptyList(),
)
private val beforeStartSeptember = BudgetMonth.BeforeStart(
    month = september,
    mainCurrency = AMD,
    startMonth = october,
    envelopes = listOf(ReferenceEnvelope(food, zero, foodActivity)),
    warnings = emptyList(),
)

private val gymRemainder = Figure(Money(200_000, AMD), emptyList())
private val novemberWithEmptyArchived = BudgetSnapshot.Ready(
    activeNovember.copy(envelopes = activeNovember.envelopes + Envelope(gym, zero, zero, zero, zero, zero)),
)
private val sub = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000035"))
private val categoriesWithArchivedGroup = categoryList + listOf(
    Category(gym, null, "Gym", CategoryKind.EXPENSE, true, false, null, null, null, meta),
    Category(sub, gym, "Pool", CategoryKind.EXPENSE, true, false, null, null, null, meta),
)
private val novemberWithArchivedGroup = BudgetSnapshot.Ready(
    activeNovember.copy(
        envelopes = activeNovember.envelopes + listOf(Envelope(gym, zero, zero, zero, zero, zero), Envelope(sub, zero, zero, zero, zero, zero)),
    ),
)
private val novemberWithRichArchived = BudgetSnapshot.Ready(
    activeNovember.copy(envelopes = activeNovember.envelopes + Envelope(gym, gymRemainder, zero, zero, gymRemainder, zero)),
)

private val categoriesWithArchivedParent = listOf(
    Category(uncategorized, null, "Uncategorized", CategoryKind.EXPENSE, false, true, null, null, null, meta),
    Category(home, null, "Home", CategoryKind.EXPENSE, true, false, null, null, null, meta),
    Category(rent, home, "Rent", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(food, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta),
)

private val current = BudgetSnapshot.Ready(activeNovember)
private val previous = BudgetSnapshot.Ready(activeOctober)

private val foodVisual = CategoryVisual("category", categoryColorOf(null, food))
private val homeVisual = CategoryVisual("category", categoryColorOf(null, home))
private val uncategorizedVisual = CategoryVisual("category", categoryColorOf(null, uncategorized))
private val foodRow = AllocateRow(food, "Food", foodVisual, Money(1_000_000, AMD), Money(-630_000, AMD), Money(1_420_000, AMD))
private val rentRow = AllocateRow(
    rent, "Rent", homeVisual, Money(3_000_000, AMD), Money(3_000_000, AMD), null, role = EnvelopeRole.Child, treeLine = TreeLine.Last,
)
private val homePoolRow = AllocateRow(
    home, "Home", homeVisual, Money(0, AMD), Money(0, AMD), null, role = EnvelopeRole.Pool, groupTotal = Money(3_000_000, AMD),
)
private val uncategorizedRow = AllocateRow(uncategorized, "Без категории", uncategorizedVisual, Money(0, AMD), Money(0, AMD), null)
private val gymVisual = CategoryVisual("category", categoryColorOf(null, gym))
private val gymEmptyRow = AllocateRow(gym, "Gym", gymVisual, Money(0, AMD), Money(0, AMD), null, archived = true)
private val gymRemainderRow = AllocateRow(gym, "Gym", gymVisual, Money(0, AMD), Money(200_000, AMD), null, archived = true)
private val readyNovember = AllocateUiState.Ready(
    month = november,
    previousMonth = october,
    mainCurrency = AMD,
    free = Money(7_000_000, AMD),
    items = listOf(foodRow, homePoolRow, rentRow, uncategorizedRow),
)

private val coverage1500 = Figure(Money(1_500, AMD), listOf(BreakdownLine.CoveredFromGroupLine(rent, home, november, Money(1_500, AMD))))
private val gave1500 = Figure(Money(-1_500, AMD), listOf(BreakdownLine.CoveredChildLine(home, rent, november, Money(-1_500, AMD))))
private val homeAllocated5000 = Figure(Money(5_000, AMD), emptyList())
private val homeLeft3500 = Figure(Money(3_500, AMD), emptyList())
private val rentMinus1000 = Figure(Money(-1_000, AMD), emptyList())
private val novemberCovered = BudgetSnapshot.Ready(
    activeNovember.copy(
        envelopes = listOf(
            Envelope(home, zero, homeAllocated5000, zero, homeLeft3500, zero, covered = gave1500),
            Envelope(rent, zero, rentAllocated, zero, zero, zero, covered = coverage1500),
        ),
    ),
)
private val novemberShort = BudgetSnapshot.Ready(
    activeNovember.copy(
        envelopes = listOf(
            Envelope(home, zero, homeAllocated5000, zero, zero, zero, covered = Figure(Money(-5_000, AMD), emptyList())),
            Envelope(rent, zero, rentAllocated, zero, rentMinus1000, zero, covered = Figure(Money(5_000, AMD), emptyList())),
        ),
    ),
)

class AllocateUiMapperTest {

    @Test
    fun `WHEN active month mapped EXPECT parent of a group is a row with the group total and subcategories follow in the tree`() {
        // Prepare
        val expected = readyNovember

        // Do
        val actual = AllocateUiMapper.allocate(current, previous, categoryList, emptyMap())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN previous month has spending and a refund EXPECT spent is the sum of spending rounded to whole units`() {
        // Prepare
        val expected = Money(1_420_000, AMD)

        // Do
        val actual = (AllocateUiMapper.allocate(current, previous, categoryList, emptyMap()) as AllocateUiState.Ready)
            .rows.first { it.categoryId == food }.lastMonthSpent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN previous month had an allocation EXPECT row carries it`() {
        // Prepare
        val octoberAllocated = BudgetSnapshot.Ready(
            activeOctober.copy(envelopes = listOf(Envelope(rent, zero, rentAllocated, zero, rentAllocated, zero), Envelope(food, zero, zero, foodActivity, zero, zero))),
        )
        val expected = listOf(Money(3_000_000, AMD), null)

        // Do
        val actual = (AllocateUiMapper.allocate(current, octoberAllocated, categoryList, emptyMap()) as AllocateUiState.Ready)
            .rows.filter { it.categoryId == rent || it.categoryId == food }.sortedBy { it.categoryId != rent }.map { it.lastMonthAllocated }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money was taken out of an envelope last month EXPECT nothing to repeat`() {
        // Prepare
        val takenOut = Figure(Money(-2_000_000, AMD), emptyList())
        val octoberTakenOut = BudgetSnapshot.Ready(
            activeOctober.copy(envelopes = listOf(Envelope(rent, rentAllocated, takenOut, zero, Figure(Money(1_000_000, AMD), emptyList()), zero))),
        )
        val expected: Money? = null

        // Do
        val actual = (AllocateUiMapper.allocate(current, octoberTakenOut, categoryList, emptyMap()) as AllocateUiState.Ready)
            .rows.first { it.categoryId == rent }.lastMonthAllocated

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN previous month has no spending EXPECT spent is null`() {
        // Prepare
        val expected: Money? = null

        // Do
        val actual = (AllocateUiMapper.allocate(current, previous, categoryList, emptyMap()) as AllocateUiState.Ready)
            .rows.first { it.categoryId == rent }.lastMonthSpent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN previous month is before the start EXPECT spent taken from reference envelope`() {
        // Prepare
        val currentOctober = BudgetSnapshot.Ready(activeNovember.copy(month = october))
        val expected = Money(1_420_000, AMD)

        // Do
        val actual = (
            AllocateUiMapper.allocate(currentOctober, BudgetSnapshot.Ready(beforeStartSeptember), categoryList, emptyMap())
                as AllocateUiState.Ready
            ).rows.first { it.categoryId == food }.lastMonthSpent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft differs from allocated EXPECT row shows draft and free reduced by the difference`() {
        // Prepare
        val expected = readyNovember.copy(
            free = Money(5_000_000, AMD),
            items = readyNovember.items.map {
                when (it) {
                    rentRow -> rentRow.copy(allocated = Money(5_000_000, AMD), held = Money(5_000_000, AMD), pending = true)
                    homePoolRow -> homePoolRow.copy(groupTotal = Money(5_000_000, AMD))
                    else -> it
                }
            },
        )

        // Do
        val actual = AllocateUiMapper.allocate(current, previous, categoryList, mapOf(rent to Money(5_000_000, AMD)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group has subcategories EXPECT its own envelope first even while empty`() {
        // Prepare
        val expected = homePoolRow

        // Do
        val actual = (AllocateUiMapper.allocate(current, previous, categoryList, emptyMap()) as AllocateUiState.Ready)
            .rows.first { it.categoryId == home }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived envelope has no money EXPECT it is not in the list`() {
        // Prepare
        val expected = readyNovember

        // Do
        val actual = AllocateUiMapper.allocate(novemberWithEmptyArchived, previous, categoriesWithArchived, emptyMap())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived envelope has no money but is pinned EXPECT its row stays`() {
        // Prepare
        val expected = readyNovember.copy(
            items = listOf(foodRow, gymEmptyRow, homePoolRow, rentRow, uncategorizedRow),
        )

        // Do
        val actual = AllocateUiMapper.allocate(novemberWithEmptyArchived, previous, categoriesWithArchived, emptyMap(), setOf(gym))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all envelopes of a group with subcategories are hidden archived EXPECT no header and no rows of the group`() {
        // Prepare
        val expected = readyNovember

        // Do
        val actual = AllocateUiMapper.allocate(novemberWithArchivedGroup, previous, categoriesWithArchivedGroup, emptyMap())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent of a group is archived without money and subcategories are shown EXPECT read-only header before subcategories`() {
        // Prepare
        val expected = readyNovember.copy(
            items = listOf(foodRow, AllocateGroupHeader(home, "Home", homeVisual, Money(3_000_000, AMD)), rentRow, uncategorizedRow),
        )

        // Do
        val actual = AllocateUiMapper.allocate(current, previous, categoriesWithArchivedParent, emptyMap())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived envelope has a remainder EXPECT its row is in the list`() {
        // Prepare
        val expected = readyNovember.copy(
            items = listOf(foodRow, gymRemainderRow, homePoolRow, rentRow, uncategorizedRow),
        )

        // Do
        val actual = AllocateUiMapper.allocate(novemberWithRichArchived, previous, categoriesWithArchived, emptyMap())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocated value was typed earlier EXPECT row marked as typed`() {
        // Prepare
        val expected = readyNovember.copy(
            items = readyNovember.items.map { if (it == rentRow) rentRow.copy(typed = true) else it },
        )

        // Do
        val actual = AllocateUiMapper.allocate(current, previous, categoryList, emptyMap(), emptySet(), mapOf(rent to setOf(Money(3_000_000, AMD))))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft equals allocated EXPECT draft ignored`() {
        // Prepare
        val expected = readyNovember

        // Do
        val actual = AllocateUiMapper.allocate(current, previous, categoryList, mapOf(rent to Money(3_000_000, AMD)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope available is negative EXPECT overspending is its absolute value`() {
        // Prepare
        val expected = Money(630_000, AMD)

        // Do
        val actual = (AllocateUiMapper.allocate(current, previous, categoryList, emptyMap()) as AllocateUiState.Ready)
            .rows.first { it.categoryId == food }.overspending

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is before the start EXPECT unavailable`() {
        // Prepare
        val expected = AllocateUiState.Unavailable

        // Do
        val actual = AllocateUiMapper.allocate(BudgetSnapshot.Ready(beforeStartSeptember), previous, categoryList, emptyMap())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory overspending is covered EXPECT own envelope row shows what it gave and the subcategory what it got`() {
        // Prepare
        val expected = listOf(Money(1_500, AMD), Money(1_500, AMD))

        // Do
        val rows = (AllocateUiMapper.allocate(novemberCovered, previous, categoryList, emptyMap()) as AllocateUiState.Ready).rows
        val actual = listOf(rows.first { it.categoryId == home }.covered, rows.first { it.categoryId == rent }.covered)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory stays overspent EXPECT own envelope row carries the uncovered sum`() {
        // Prepare
        val expected = Money(1_000, AMD)

        // Do
        val rows = (AllocateUiMapper.allocate(novemberShort, previous, categoryList, emptyMap()) as AllocateUiState.Ready).rows
        val actual = rows.first { it.categoryId == home }.childrenUncovered

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft typed for a subcategory EXPECT group total is the sum of allocated with drafts`() {
        // Prepare
        val expected = Money(5_000 + 4_000, AMD)

        // Do
        val state = AllocateUiMapper.allocate(novemberCovered, previous, categoryList, mapOf(rent to Money(4_000, AMD))) as AllocateUiState.Ready
        val actual = state.rows.first { it.categoryId == home }.groupTotal

        // Check
        assertEquals(expected, actual)
    }
}
